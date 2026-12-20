package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Map;

/**
 * Fixture Module {@code test/http-ext}: a Module outside the {@code http} package using the HTTP span model's API,
 * on the fixture classes of {@code com.example.http}. An attribute through {@code serverAttr}, a key through
 * {@code serverKey}, the keyed {@code setServerAttr} and a route through {@code serverRoute} ({@code ExtCalls}); outer client begin points with
 * {@code CLIENT_GUARD} ({@code OuterClient}, with and without a carrier); a wire client with {@code WIRE_GUARD}
 * ({@code WireClient}).
 */
public class HttpExtTestModule extends AgentModule {

    private static final String EXT = "com.example.http.ExtCalls";
    private static final String OUTER = "com.example.http.OuterClient";
    private static final String WIRE = "com.example.http.WireClient";

    /** Headers in a {@code Map<String, String>}: case-insensitive get; set is a plain put (replaces a value). */
    public static final CarrierAccess MAP_CARRIER = new CarrierAccess() {
        @Override
        public String get(Object carrier, String name) {
            if (carrier instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) carrier).entrySet()) {
                    if (String.valueOf(e.getKey()).equalsIgnoreCase(name)) {
                        return String.valueOf(e.getValue());
                    }
                }
            }
            return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void set(Object carrier, String name, String value) {
            if (carrier instanceof Map) {
                ((Map<String, String>) carrier).put(name, value);
            }
        }
    };

    public HttpExtTestModule(ModuleContext ctx) {
        super(ctx);
        final HttpModule http = ctx.require(HttpModule.class);
        Spy spy = ctx.spy();

        ctx.spy().add(
            spy.instrument("HTTP_EXT_ATTR")
                .onEnter(spy.fetchArg("V", 1), http.serverAttr("ext.attr", "V"))
                .include(spy.byMethod(EXT, "attr")),
            spy.instrument("HTTP_EXT_REGISTER")
                .onEnter(spy.fetchArg("K", 1), (SpyProcessor) rec -> {
                    http.serverKey(rec.get("K"));
                    return rec;
                })
                .include(spy.byMethod(EXT, "register")),
            spy.instrument("HTTP_EXT_KEYED")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg("V", 2), (SpyProcessor) rec -> {
                    http.setServerAttr(rec.get("K"), "ext.keyed", rec.get("V"));
                    return rec;
                })
                .include(spy.byMethod(EXT, "keyed")),
            spy.instrument("HTTP_EXT_ROUTE")
                .onEnter(spy.fetchArg("R", 1), http.serverRoute("R"))
                .include(spy.byMethod(EXT, "route")));

        http.clientGroup().add(
            spy.instrument("HTTP_EXT_OUTER")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(HttpModule.F_URL, 2),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.clientBegin(HttpModule.F_REQ, MAP_CARRIER))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(OUTER, "execute"), spy.byMethod(OUTER, "executeNested"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("HTTP_EXT_OUTER_NOHDR")
                .onEnter(spy.fetchArg(HttpModule.F_URL, 1), spy.put(HttpModule.F_METHOD, "POST"),
                    http.clientBegin(null, null))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(OUTER, "executeNoHeaders"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("HTTP_EXT_WIRE")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(HttpModule.F_URL, 2),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.wireBegin(HttpModule.F_REQ, MAP_CARRIER))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(WIRE, "send"))
                .guard(HttpModule.WIRE_GUARD));
    }

    /** @return a catalog with this Module only */
    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(ModuleCatalog.entry("test/http-ext",
            "com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule", ctx -> new HttpExtTestModule(ctx)));
    }
}
