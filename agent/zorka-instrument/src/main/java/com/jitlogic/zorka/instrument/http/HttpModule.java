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
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared HTTP setup (Module {@code http}): reads the {@code http.*} keys once and builds the pieces every servlet
 * container Module uses (qualifiers, the tags chain, parameter, cookie and header copies); instruments generic
 * servlets ({@code SERVLET_HTTP}) when {@code http.instrument.servlet} is on. Declares the metric
 * {@code http.server.request.duration} (Zabbix family {@code http.server}) that the server Modules feed through
 * {@link #serverEnter()} and {@link #serverStats()}, and {@code zorka.tag.duration} for {@code http.tags}.
 */
public class HttpModule extends AgentModule {

    private static final String TAG_DESC_HINT = "the Zabbix discovery of zorka.tag.calls lists tag names only";

    /** Methods of RFC 9110 and PATCH: the other ones are {@code _OTHER} in the metric labels. */
    private static final Set<String> KNOWN_METHODS = new HashSet<String>(Arrays.asList(
        "GET", "HEAD", "POST", "PUT", "DELETE", "CONNECT", "OPTIONS", "TRACE", "PATCH"));

    private final boolean trace;
    private final boolean stats;
    private final boolean congestion;
    private final CallMetric serverDuration;
    private final CallMetric tagDuration;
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
        cfg.obsolete("http.stats.mbean", "HTTP statistics are the metric http.server.request.duration");
        serverDuration = stats ? ctx.metrics().call("http.server.request.duration", "s", "http.server",
            "http.request.method", "http.response.status_code") : null;

        trace = cfg.bool("http.trace", tm.traceEnabled());
        traceTime = cfg.longValue("http.trace.time", tm.minTraceTime());

        params = cfg.bool("http.params", trace);
        paramPrefix = cfg.string("http.params.prefix", "http.request.param.");
        paramIncludes = cfg.list("http.params.include");
        paramExcludes = cfg.list("http.params.exclude");
        paramMaxLen = cfg.intValue("http.param.maxlen", 256);

        cookies = cfg.bool("http.cookies", trace);
        cookieInPrefix = cfg.string("http.cookies.iprefix", "http.request.cookie.");
        cookieOutPrefix = cfg.string("http.cookies.oprefix", "http.response.cookie.");
        cookieIncludes = cfg.list("http.cookies.include");
        cookieExcludes = cfg.list("http.cookies.exclude");
        cookieMaxLen = cfg.intValue("http.cookie.maxlen", 128);

        headers = cfg.bool("http.headers", trace);
        headerInPrefix = cfg.string("http.headers.iprefix", "http.request.header.");
        headerOutPrefix = cfg.string("http.headers.oprefix", "http.response.header.");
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

        cfg.obsolete("http.tags.0.desc", TAG_DESC_HINT);
        for (int i = 1; cfg.has("http.tags." + i + ".uri"); i++) {
            cfg.obsolete("http.tags." + i + ".desc", TAG_DESC_HINT);
        }
        boolean tags = stats && cfg.bool("http.tags", false);
        tagDuration = tags ? ctx.metrics().call("zorka.tag.duration", "s", "zorka.tag",
            "zorka.tag.group", "zorka.tag") : null;
        tagsChain = tags ? tagsChain(cfg, spy) : null;

        if (cfg.bool("http.instrument.servlet", false)) {
            ctx.log().info("Instrumenting generic HTTP servlets enabled.");
            servlet(spy, tracer, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }
    }

    /** One flat chain: the tag by the first matching {@code http.tags.N.uri}, counted in {@code zorka.tag.duration}. */
    private SpyProcessor tagsChain(ModuleConfig cfg, Spy spy) {
        ctx.log().info("Enabling HTTP tagging ...");
        List<SpyProcessor> chain = new ArrayList<SpyProcessor>();
        chain.add(spy.put("TAG", cfg.string("http.tags.0", "OTHER")));
        for (int i = 1; cfg.has("http.tags." + i + ".uri"); i++) {
            String uri = cfg.string("http.tags." + i + ".uri", null);
            String tag = cfg.string("http.tags." + i, null);
            ctx.log().info("HTTP_TAG: " + uri + " -> " + tag);
            chain.add(spy.transform("TAG", "URI", uri, tag));
        }
        chain.add(spy.put("TAG_GROUP", "http"));
        chain.add(spy.callStats(tagDuration, "T", "TAG_GROUP", "TAG"));
        ZabbixModule.tagMetadata(ctx, "HTTP:TAGS");
        return spy.subchain(chain.toArray(new SpyProcessor[0]));
    }

    private void servlet(Spy spy, Tracer tracer, boolean dtrace, int dtraceInputFlags) {
        // Null slots are skipped by the agent.
        spy.add(spy.instrument("SERVLET_HTTP")
            .onEnter(
                spy.fetchArg("THIS", 0), spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.requestURI}"),
                trace ? spy.subchain(
                    uriQualifier,
                    tracer.begin(TraceTypes.HTTP, traceTime),
                    serverKind(),
                    tracer.attr("url.path", "URI"),
                    tracer.formatAttrs(ctx.agentAttrs(), "servlet.info", "${THIS.servletInfo}"),
                    headers ? headersProcessor(true, false) : null,
                    dtrace && headers ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null,
                serverEnter())
            .onError(spy.fetchError("EX"), errorAttrs())
            .onSubmit(
                spy.strTime("TIME"),
                spy.format("STATUS", "${RESP.status}"),
                spy.format("METHOD", "${REQ.method}"),
                spy.get("USER", "REQ", "remoteUser"),
                trace ? spy.subchain(
                    uriQualifier,
                    tracer.attr("http.response.status_code", "STATUS"),
                    tracer.attr("http.request.method", "METHOD"),
                    tracer.filterBy("STATUS", null, errorCodes, null, null),
                    tracer.attr("enduser.id", "USER"),
                    cookies ? cookiesProcessor(true, true) : spy.put("COOKIES", ""),
                    headers ? headersProcessor(false, true) : null,
                    params ? paramProcessor() : spy.put("PARAMS", "")
                ) : null,
                statusError(true),
                redirQualifier,
                serverStats(),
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

    /**
     * @return counts the request as in flight in {@code http.server.request.duration} (the family's {@code threads});
     *         null without {@code http.stats} and {@code http.stats.congestion}. Put it in {@code onEnter}, after
     *         every filter, as {@link Spy#callEnter} says.
     */
    public SpyProcessor serverEnter() {
        return stats && congestion ? ctx.spy().callEnter(serverDuration) : null;
    }

    /**
     * @return records the request in {@code http.server.request.duration} (use it in {@code onSubmit}): the label
     *         values are the {@code METHOD} field normalised by {@link #methodLabel} (into {@code METHOD_LABEL}) and
     *         {@code STATUS}; an error is the error stage of the record with {@code ERROR_TYPE} as the type. Null
     *         without {@code http.stats}. Put it after {@link #statusError} and ahead of nothing that drops records.
     */
    public SpyProcessor serverStats() {
        return stats ? ctx.spy().subchain(methodLabel("METHOD", "METHOD_LABEL"),
            ctx.spy().callStats(serverDuration, "T", "METHOD_LABEL", "STATUS")) : null;
    }

    /**
     * @return marks the request as an error (the record, and the trace when {@code traceMark}) when {@code STATUS}
     *         is in {@code http.error.codes}; its {@code ERROR_TYPE} is then the status, unless an exception set
     *         it already
     */
    public SpyProcessor statusError(boolean traceMark) {
        Spy spy = ctx.spy();
        return spy.subchain(
            spy.valSetFilter("STATUS", errorCodes),
            rec -> {
                if (rec.get(Spy.ERROR_TYPE) == null) {
                    rec.put(Spy.ERROR_TYPE, rec.get("STATUS"));
                }
                return rec;
            },
            spy.markError(),
            traceMark ? ctx.tracer().markError() : null);
    }

    /**
     * @return for {@code onError}, after {@code spy.fetchError("EX")}: {@code ERROR_TYPE} is the exception class
     *         name; with tracing, the trace is submitted and has {@code error.type} and {@code exception.message}
     */
    public SpyProcessor errorAttrs() {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.subchain(
            spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
            trace ? spy.subchain(
                uriQualifier,
                tracer.flags(Tracer.SUBMIT_TRACE),
                tracer.formatAttr("error.type", "${EX.class.name}"),
                tracer.formatAttr("exception.message", "${EX.message}")
            ) : null);
    }

    /** @return sets {@code span.kind=SERVER} on the Span just begun */
    public SpyProcessor serverKind() {
        return ctx.tracer().formatAttr("span.kind", "SERVER");
    }

    /**
     * @return puts {@code dst} (even when the source is null, then as null: the label is absent): the method in
     *         {@code src} when it is one of GET, HEAD, POST, PUT, DELETE, CONNECT, OPTIONS, TRACE or PATCH
     *         (case-sensitive, as OpenTelemetry has it), else {@code _OTHER}, as a metric label
     */
    public static SpyProcessor methodLabel(final String src, final String dst) {
        return rec -> {
            Object m = rec.get(src);
            String s = m != null ? m.toString() : null;
            rec.put(dst, s == null ? null : KNOWN_METHODS.contains(s) ? s : "_OTHER");
            return rec;
        };
    }

    /** @return 443 for {@code https}, 80 for {@code http} (case-insensitive), else null: the {@code server.port} default */
    public static Integer defaultPort(String scheme) {
        return "https".equalsIgnoreCase(scheme) ? Integer.valueOf(443)
            : "http".equalsIgnoreCase(scheme) ? Integer.valueOf(80) : null;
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
     *         header under {@code <prefix><name>}, the name in lower case
     */
    public AttrCopy headerCopy(AttrCopy shape, boolean in) {
        AttrCopy c = shape.prefix(in ? headerInPrefix : headerOutPrefix).include(headerIncludes)
            .exclude(headerExcludes).ignoreCase().lowerCase().maxLen(headerMaxLen).first();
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
     *         also sets record field {@code REDIRECT} from its {@code Location} header (see {@link #location})
     */
    public SpyProcessor headersProcessor(boolean in, boolean out) {
        Tracer tracer = ctx.tracer();
        return chain(
            in ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", "REQ"), true)) : null,
            out ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", "RESP"), false)) : null,
            out ? redirect(ctx.dyn(), this) : null);
    }

    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            Object resp = rec.get("RESP");
            http.location(rec, resp != null ? dyn.call(resp, "getHeader", "Location") : null);
            return rec;
        };
    }

    /**
     * Sets the record field {@code REDIRECT} that {@code http.redir.errors} matches, from the {@code Location} of
     * a response. Nothing for a null location. The Location attribute itself is written by {@link #headerCopy}
     * with the other response headers, under {@code http.headers.oprefix}, {@code exclude} and {@code maxlen}.
     */
    public void location(Map<String, Object> rec, Object location) {
        if (location != null) {
            rec.put("REDIRECT", location);
        }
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
