/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared HTTP setup (Module {@code http}): reads the {@code http.*} keys once and builds the pieces every servlet
 * container Module uses (qualifiers, the tags chain, parameter, cookie and header copies); instruments generic
 * servlets ({@code SERVLET_HTTP}) when {@code http.instrument.servlet} is on; answers the {@code http.*} Zabbix keys.
 */
public class HttpModule extends AgentModule {

    private static final String MBS = "java";

    private final boolean trace;
    private final boolean stats;
    private final boolean congestion;
    private final String mbean;
    private final int statsAction;
    private final boolean params;
    private final boolean cookies;
    private final boolean headers;
    private final long traceTime;
    private final Set<String> errorCodes;

    private final String paramPrefix;
    private final List<String> paramIncludes;
    private final List<String> paramExcludes;
    private final int paramMaxLen;

    private final String cookieInPrefix;
    private final String cookieOutPrefix;
    private final List<String> cookieIncludes;
    private final List<String> cookieExcludes;
    private final int cookieMaxLen;

    private final String headerInPrefix;
    private final String headerOutPrefix;
    private final List<String> headerIncludes;
    private final List<String> headerExcludes;
    private final int headerMaxLen;

    private final SpyProcessor uriQualifier;
    private final SpyProcessor redirQualifier;
    private final SpyProcessor tagsChain;

    public HttpModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        stats = cfg.bool("http.stats", true);
        congestion = cfg.bool("http.stats.congestion", true);
        mbean = cfg.string("http.stats.mbean", "zorka:type=ZorkaStats,name=HttpStats");
        statsAction = congestion ? Spy.ACTION_EXIT | Spy.ACTION_STATS : Spy.ACTION_STATS;

        trace = cfg.bool("http.trace", tm.traceEnabled());
        traceTime = cfg.longValue("http.trace.time", tm.minTraceTime());

        params = cfg.bool("http.params", trace);
        paramPrefix = cfg.string("http.params.prefix", "http.param.");
        paramIncludes = cfg.list("http.params.include");
        paramExcludes = cfg.list("http.params.exclude");
        paramMaxLen = cfg.intValue("http.param.maxlen", 256);

        cookies = cfg.bool("http.cookies", trace);
        cookieInPrefix = cfg.string("http.cookies.iprefix", "http.cookie.in.");
        cookieOutPrefix = cfg.string("http.cookies.oprefix", "http.cookie.out.");
        cookieIncludes = cfg.list("http.cookies.include");
        cookieExcludes = cfg.list("http.cookies.exclude");
        cookieMaxLen = cfg.intValue("http.cookie.maxlen", 128);

        headers = cfg.bool("http.headers", trace);
        headerInPrefix = cfg.string("http.headers.iprefix", "http.header.in.");
        headerOutPrefix = cfg.string("http.headers.oprefix", "http.header.out.");
        headerIncludes = cfg.list("http.headers.include");
        headerExcludes = cfg.list("http.headers.exclude");
        headerMaxLen = cfg.intValue("http.headers.maxlen", 256);

        uriQualifier = spy.stringMatcher("URI", cfg.list("http.trace.include"),
            cfg.list("http.trace.exclude", "/favicon.ico"));

        errorCodes = Collections.unmodifiableSet(cfg.set("http.error.codes"));

        redirQualifier = cfg.has("http.redir.errors")
            ? spy.subchain(
                spy.stringMatcher("REDIRECT", cfg.list("http.redir.errors"), Collections.<String>emptyList()),
                tracer.traceFlags("HTTP", Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK))
            : null;

        ZabbixModule.tagMetadata(ctx, "HTTP");

        tagsChain = stats && cfg.bool("http.tags", false) ? tagsChain(cfg, spy) : null;

        if (cfg.bool("http.instrument.servlet", false)) {
            ctx.log().info("Instrumenting generic HTTP servlets enabled.");
            servlet(spy, tracer, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }
    }

    /** One flat chain, as the {@code http} script built with {@code subchain(...).with(...)}. */
    private SpyProcessor tagsChain(ModuleConfig cfg, Spy spy) {
        ctx.log().info("Enabling HTTP tagging ...");
        List<SpyProcessor> chain = new ArrayList<SpyProcessor>();
        chain.add(spy.put("TAG", cfg.string("http.tags.0", "OTHER")));
        chain.add(spy.put("TAG_DESC", cfg.string("http.tags.0.desc", "Other pages")));
        Map<String, String> descriptions = new LinkedHashMap<String, String>();
        for (int i = 1; cfg.has("http.tags." + i + ".uri"); i++) {
            String uri = cfg.string("http.tags." + i + ".uri", null);
            String tag = cfg.string("http.tags." + i, null);
            ctx.log().info("HTTP_TAG: " + uri + " -> " + tag);
            descriptions.put(tag, cfg.string("http.tags." + i + ".desc", "${TAG}"));
            chain.add(spy.transform("TAG", "URI", uri, tag));
        }
        ctx.jmx().registerStats(MBS, mbean, "byTag", "HTTP stats by tag classifiers", descriptions);
        chain.add(spy.zorkaStats(MBS, mbean, "byTag", "${TAG}"));
        ZabbixModule.tagMetadata(ctx, "HTTP:TAGS");
        return spy.subchain(chain.toArray(new SpyProcessor[0]));
    }

    private void servlet(Spy spy, Tracer tracer, boolean dtrace, int dtraceInputFlags) {
        // Chain as in the http script, null slots included (the agent skips them).
        spy.add(spy.instrument("SERVLET_HTTP")
            .onEnter(
                spy.fetchArg("THIS", 0), spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.requestURI}"),
                trace ? spy.subchain(
                    uriQualifier,
                    tracer.begin("http", traceTime),
                    tracer.attr("http.url", "URI"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.servlet.info", "${THIS.servletInfo}"),
                    headers ? headersProcessor(true, false) : null,
                    dtrace && headers ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null,
                congestion ? spy.zorkaStats(MBS, mbean, "stats", "ALL", "T", null, Spy.ACTION_ENTER) : null)
            .onReturn(spy.put("ERR", ""))
            .onError(spy.fetchError("EX"), spy.format("ERR", "${EX}"),
                trace ? spy.subchain(
                    uriQualifier,
                    tracer.flags(Tracer.SUBMIT_TRACE),
                    tracer.attr("ERR", "ERR")
                ) : null)
            .onSubmit(
                spy.strTime("TIME"),
                spy.format("STATUS", "${RESP.status}"),
                spy.get("USER", "REQ", "remoteUser"),
                trace ? spy.subchain(
                    uriQualifier,
                    tracer.attr("http.status_code", "STATUS"),
                    tracer.formatAttr("http.method", "${REQ.method}"),
                    tracer.filterBy("STATUS", null, errorCodes, null, null),
                    tracer.attr("http.user", "USER"),
                    cookies ? cookiesProcessor(true, true) : spy.put("COOKIES", ""),
                    headers ? headersProcessor(false, true) : null,
                    params ? paramProcessor() : spy.put("PARAMS", "")
                ) : null,
                spy.subchain(
                    spy.valSetFilter("STATUS", errorCodes),
                    spy.markError(), tracer.markError()),
                redirQualifier,
                stats ? spy.zorkaStats(MBS, mbean, "stats", "ALL", "T", null, statsAction) : null,
                tagsChain)
            .include(spy.byInterfaceAndMethod(0, "javax.servlet.Servlet", "service", "void",
                "javax.servlet.ServletRequest", "javax.servlet.ServletResponse")));
    }

    // Accessors

    /** @return {@code http.trace}: trace HTTP requests (default: {@code tracer}) */
    public boolean trace() {
        return trace;
    }

    /** @return {@code http.stats}: collect request statistics (default yes) */
    public boolean stats() {
        return stats;
    }

    /** @return {@code http.stats.congestion}: count requests in progress (default yes) */
    public boolean congestion() {
        return congestion;
    }

    /** @return {@code http.params}: copy request parameters (default: {@link #trace()}) */
    public boolean params() {
        return params;
    }

    /** @return {@code http.cookies}: copy cookies (default: {@link #trace()}) */
    public boolean cookies() {
        return cookies;
    }

    /** @return {@code http.headers}: copy headers (default: {@link #trace()}) */
    public boolean headers() {
        return headers;
    }

    /** @return {@code http.stats.mbean}: MBean of the HTTP statistics */
    public String mbean() {
        return mbean;
    }

    /** @return actions of the submit-time {@code zorkaStats}: stats, plus exit counting with congestion */
    public int statsAction() {
        return statsAction;
    }

    /** @return {@code http.trace.time} in ms (default: {@code tracer.min.trace.time}) */
    public long traceTime() {
        return traceTime;
    }

    /** @return {@code http.error.codes}: status codes that mark a request as an error (unmodifiable) */
    public Set<String> errorCodes() {
        return errorCodes;
    }

    /** @return filter on {@code URI} by {@code http.trace.include} / {@code http.trace.exclude} */
    public SpyProcessor uriQualifier() {
        return uriQualifier;
    }

    /** @return marks the trace as an error when {@code REDIRECT} matches {@code http.redir.errors}; null when unset */
    public SpyProcessor redirQualifier() {
        return redirQualifier;
    }

    /** @return tags the request by {@code http.tags.N.uri} and counts it by tag; null when {@code http.tags} is off */
    public SpyProcessor tagsChain() {
        return tagsChain;
    }

    // Copies

    /**
     * @param shape where a container keeps its request parameters
     * @return {@code shape} with the {@code http.params.*} prefix and filters, {@code http.param.maxlen}, and the
     *         query string in record field {@code PARAMS}
     */
    public AttrCopy paramCopy(AttrCopy shape) {
        return shape.prefix(paramPrefix).include(paramIncludes).exclude(paramExcludes).maxLen(paramMaxLen)
            .first().query("PARAMS");
    }

    /**
     * @param shape where a container keeps its cookies
     * @param in    true for request cookies, false for response cookies
     * @return {@code shape} with the {@code http.cookies.*} prefix and filters and {@code http.cookie.maxlen}
     */
    public AttrCopy cookieCopy(AttrCopy shape, boolean in) {
        return shape.prefix(in ? cookieInPrefix : cookieOutPrefix).include(cookieIncludes).exclude(cookieExcludes)
            .maxLen(cookieMaxLen).first();
    }

    /**
     * @param shape where a container keeps its headers
     * @param in    true for request headers (context headers also go into the record), false for response headers
     * @return {@code shape} with the {@code http.headers.*} prefix, filters and maxlen; the first value of each
     *         header under {@code <prefix><name>.0}
     */
    public AttrCopy headerCopy(AttrCopy shape, boolean in) {
        AttrCopy c = shape.prefix(in ? headerInPrefix : headerOutPrefix).include(headerIncludes)
            .exclude(headerExcludes).ignoreCase().maxLen(headerMaxLen).firstIndexed();
        return in ? c.ctxHeaders() : c;
    }

    // Processors on servlet-style REQ / RESP

    /** @return copies the parameters of the servlet request {@code REQ} ({@code getParameterMap()}) */
    public SpyProcessor paramProcessor() {
        return ctx.tracer().copyAttrs(paramCopy(AttrCopy.map("REQ", "parameterMap")));
    }

    /** @return copies the cookies of the servlet request {@code REQ} and / or response {@code RESP} */
    public SpyProcessor cookiesProcessor(boolean in, boolean out) {
        Tracer tracer = ctx.tracer();
        return chain(
            in ? tracer.copyAttrs(cookieCopy(AttrCopy.pairs("REQ", "cookies"), true)) : null,
            out ? tracer.copyAttrs(cookieCopy(AttrCopy.pairs("RESP", "cookies"), false)) : null);
    }

    /**
     * @return copies the headers of the servlet request {@code REQ} and / or response {@code RESP}; for the response
     *         also sets attribute and record field {@code REDIRECT} from its {@code Location} header
     */
    public SpyProcessor headersProcessor(boolean in, boolean out) {
        Tracer tracer = ctx.tracer();
        return chain(
            in ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", "REQ"), true)) : null,
            out ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", "RESP"), false)) : null,
            out ? redirect(ctx.dyn(), tracer) : null);
    }

    private static SpyProcessor redirect(final Dyn dyn, final Tracer tracer) {
        return rec -> {
            Object resp = rec.get("RESP");
            Object location = resp != null ? dyn.call(resp, "getHeader", "Location") : null;
            if (location != null) {
                tracer.newAttr("REDIRECT", location);
                rec.put("REDIRECT", location);
            }
            return rec;
        };
    }

    // Zabbix Keys; attr is the statistics attribute of the MBean (stats, byTag), tag the statistic in it.

    /** @return discovery of the statistics in attribute {@code attr}, the names under {@code tag}, with descriptions */
    @ZabbixKey("http.discovery")
    public String discovery(String attr, String tag) {
        return ctx.jmx().discovery(ctx.jmx().query(MBS, mbean, "name", "type")
            .get(attr).listAs("**", tag).getValueAs("description", "DESC"));
    }

    /** @return number of calls; 0 when there is no such statistic */
    @ZabbixKey("http.calls")
    public Object calls(String attr, String tag) {
        return stat(attr, tag, "calls");
    }

    /** @return number of errors; 0 when there is no such statistic */
    @ZabbixKey("http.errors")
    public Object errors(String attr, String tag) {
        return stat(attr, tag, "errors");
    }

    /** @return peak execution time since the last read; 0 when there is no such statistic */
    @ZabbixKey("http.peak")
    public Object peak(String attr, String tag) {
        return stat(attr, tag, "maxTimeCLR");
    }

    /** @return peak number of threads since the last read; 0 when there is no such statistic (Fix 2) */
    @ZabbixKey("http.threads")
    public Object threads(String attr, String tag) {
        return stat(attr, tag, "maxThreadsCLR");
    }

    /** @return average execution time over 1 minute; null when it cannot be calculated yet */
    @ZabbixKey("http.avg1")
    public Double avg1(String attr, String tag) {
        return ctx.jmx().rate(MBS, mbean, attr, tag, "time", "calls", "AVG1");
    }

    /** @return average execution time over 5 minutes */
    @ZabbixKey("http.avg5")
    public Double avg5(String attr, String tag) {
        return ctx.jmx().rate(MBS, mbean, attr, tag, "time", "calls", "AVG5");
    }

    /** @return average execution time over 15 minutes */
    @ZabbixKey("http.avg15")
    public Double avg15(String attr, String tag) {
        return ctx.jmx().rate(MBS, mbean, attr, tag, "time", "calls", "AVG15");
    }

    private Object stat(String attr, String tag, String field) {
        Object v = ctx.jmx().get(MBS, mbean, attr, tag, field);
        return v != null ? v : 0;
    }

    private SpyProcessor chain(SpyProcessor... ps) {
        List<SpyProcessor> l = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : ps) {
            if (p != null) {
                l.add(p);
            }
        }
        return l.size() == 1 ? l.get(0) : ctx.spy().subchain(l.toArray(new SpyProcessor[0]));
    }
}
