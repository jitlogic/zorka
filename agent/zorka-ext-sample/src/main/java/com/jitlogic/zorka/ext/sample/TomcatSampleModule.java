package com.jitlogic.zorka.ext.sample;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.ZabbixKey;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Sample Module: adds the attribute {@code sample.request} ({@code <HTTP method> <request URI>}, e.g.
 * {@code GET /hello}) to the {@code http} trace of every request Tomcat serves, counts the requests (Zabbix Key
 * {@code sample.requests}) and logs the count when it stops.
 *
 * <p>The spy definition runs in {@code StandardHostValve.invoke}, inside the trace the built-in
 * {@code apache/catalina} Module begins in {@code StandardEngineValve.invoke}. The constructor does all the setup and
 * uses only class <em>names</em>: it never loads a Tomcat class.</p>
 */
public class TomcatSampleModule extends AgentModule {

    private final AtomicLong requests = new AtomicLong();

    public TomcatSampleModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        final Dyn dyn = ctx.dyn();

        // A lambda is a processor. It sees the request only through SampleRequest (no servlet or Tomcat classes).
        SpyProcessor describe = rec -> {
            SampleRequest req = dyn.as(SampleRequest.class, rec.get("REQ"));
            if (req != null) {
                rec.put("SAMPLE", req.getMethod() + " " + req.getRequestURI());
                requests.incrementAndGet();
            }
            return rec;
        };

        spy.add(spy.instrument("SAMPLE_TOMCAT")
                .include(spy.byMethod("org.apache.catalina.core.StandardHostValve", "invoke"))
                .onEnter(spy.fetchArg("REQ", 1), describe, ctx.tracer().attr("sample.request", "SAMPLE")));

        ctx.onStop(() -> ctx.log().info("stopped after {} requests", requests.get()));
    }

    /** @return the number of requests seen since this Module was created */
    @ZabbixKey("sample.requests")
    public long requests() {
        return requests.get();
    }
}
