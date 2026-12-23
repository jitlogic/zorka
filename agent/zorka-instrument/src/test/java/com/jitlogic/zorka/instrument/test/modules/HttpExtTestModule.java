package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.HttpPoolGauges;

import java.util.Map;

/**
 * Fixture Module {@code test/http-ext}: a Module outside the {@code http} package using the HTTP span model's API,
 * on the fixture classes of {@code com.example.http}. An attribute through {@code serverAttr}, a key through
 * {@code serverKey}, the keyed {@code setServerAttr} and a route through {@code serverRoute} ({@code ExtCalls}); outer client begin points with
 * {@code CLIENT_GUARD} ({@code OuterClient}, with and without a carrier, and without URL and method, also one that may
 * send no HTTP); a wire client with {@code WIRE_GUARD}
 * ({@code WireClient}, also the deferred form and the deferred one that counts no attempt); keyed client requests and claimed keys ({@code KeyedCalls}, driven by
 * {@code NestedCalls}), and a method covered by another client Span ({@code KeyedCalls.cover}).
 */
public class HttpExtTestModule extends AgentModule {

    private static final String EXT = "com.example.http.ExtCalls";
    private static final String OUTER = "com.example.http.OuterClient";
    private static final String WIRE = "com.example.http.WireClient";
    private static final String KEYED = "com.example.http.KeyedCalls";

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
                .include(spy.byMethod(EXT, "route")),
            spy.instrument("HTTP_EXT_EXCHANGE")
                .onEnter(spy.fetchArg("X", 1), spy.fetchArg("V", 2), (SpyProcessor) rec -> {
                    http.setServerAttr(http.webExchange(rec.get("X")), "ext.exchange", rec.get("V"));
                    return rec;
                })
                .include(spy.byMethod(EXT, "exchange")));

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
            spy.instrument("HTTP_EXT_OUTER_BARE")
                .onEnter(http.clientBegin(null, null))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(OUTER, "executeBare"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("HTTP_EXT_OUTER_OPTIONAL")
                .onEnter(spy.put(HttpModule.F_HTTP_OPTIONAL, true), http.clientBegin(null, null))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(OUTER, "executeOptional"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("HTTP_EXT_WIRE")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(HttpModule.F_URL, 2),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.wireBegin(HttpModule.F_REQ, MAP_CARRIER))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(WIRE, "send"))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("HTTP_EXT_WIRE_DEFERRED")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(HttpModule.F_URL, 2),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.wireBegin(HttpModule.F_REQ, MAP_CARRIER, true))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(WIRE, "sendDeferred"))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("HTTP_EXT_WIRE_UNCOUNTED")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(HttpModule.F_URL, 2),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.wireBegin(HttpModule.F_REQ, MAP_CARRIER, true, false))
                .onReturn(spy.fetchRetVal(HttpModule.F_STATUS))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(WIRE, "sendUncounted"))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("HTTP_EXT_KEYED_BEGIN")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg(HttpModule.F_URL, 2), spy.fetchArg("C", 3),
                    spy.put(HttpModule.F_METHOD, "GET"),
                    http.asyncClientBegin("K", "C", MAP_CARRIER))
                .include(spy.byMethod(KEYED, "begin")),
            spy.instrument("HTTP_EXT_KEYED_END")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg(HttpModule.F_STATUS, 2), spy.fetchArg(HttpModule.F_EX, 3),
                    http.asyncClientEnd("K", HttpModule.F_STATUS, HttpModule.F_EX))
                .include(spy.byMethod(KEYED, "end")),
            spy.instrument("HTTP_EXT_KEYED_STATUS")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg(HttpModule.F_STATUS, 2),
                    http.clientStatus("K", HttpModule.F_STATUS))
                .include(spy.byMethod(KEYED, "status")),
            spy.instrument("HTTP_EXT_KEYED_RESENDS")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg("N", 2), http.clientResends("K", "N", false))
                .include(spy.byMethod(KEYED, "resends")),
            spy.instrument("HTTP_EXT_KEYED_INJECT")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg("C", 2), http.injectClaimed("K", "C", MAP_CARRIER))
                .include(spy.byMethod(KEYED, "inject")),
            spy.instrument("HTTP_EXT_KEYED_ATTEMPT")
                .onEnter(spy.fetchArg("K", 1), http.clientAttempt("K"))
                .include(spy.byMethod(KEYED, "attempt")),
            spy.instrument("HTTP_EXT_KEYED_INJECT_ABSENT")
                .onEnter(spy.fetchArg("K", 1), spy.fetchArg("C", 2), http.injectIfAbsent("K", "C", MAP_CARRIER))
                .include(spy.byMethod(KEYED, "injectAbsent")),
            spy.instrument("HTTP_EXT_CLAIM")
                .onEnter(spy.fetchArg("K", 1), http.claimClient("K"))
                .include(spy.byMethod(KEYED, "claim")),
            spy.instrument("HTTP_EXT_COVER")
                .onEnter(http.coverClient())
                .onSubmit(http.uncoverClient())
                .include(spy.byMethod(KEYED, "cover")));
    }

    /** A pool of the shape of the Apache connection managers: {@code getTotalStats()} with four counts. */
    public static class PoolFixture {
        public volatile int leased = 2, available = 3, max = 5, pending = 1;

        /** OkHttp's form: a no-arg method without the {@code get} prefix. */
        public int connectionCount() {
            return leased + available;
        }

        public Stats getTotalStats() {
            return new Stats(leased, available, max, pending);
        }
    }

    /** {@code PoolStats}. */
    public static class Stats {
        private final int leased, available, max, pending;

        Stats(int leased, int available, int max, int pending) {
            this.leased = leased;
            this.available = available;
            this.max = max;
            this.pending = pending;
        }

        public int getLeased() {
            return leased;
        }

        public int getAvailable() {
            return available;
        }

        public int getMax() {
            return max;
        }

        public int getPending() {
            return pending;
        }
    }

    /** Fixture Module {@code test/http-pool}: {@link HttpPoolGauges} on {@link PoolFixture}s, tracked at {@code FakeAppClass.run}. */
    public static class PoolModule extends AgentModule {
        public PoolModule(ModuleContext ctx) {
            super(ctx);
            HttpModule http = ctx.require(HttpModule.class);
            Spy spy = ctx.spy();
            HttpPoolGauges pools = new HttpPoolGauges(http.clientGroup().metrics())
                .active("totalStats", "leased").idle("totalStats", "available")
                .max("totalStats", "max").pending("totalStats", "pending").count("connectionCount");
            http.clientGroup().add(spy.instrument("HTTP_EXT_POOL")
                .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run"))
                .onReturn(pools.trackState(spy, "THIS", "NAME")));
        }
    }

    /** @return a catalog with this Module and {@code test/http-pool} */
    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            ModuleCatalog.entry("test/http-ext",
                "com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule", ctx -> new HttpExtTestModule(ctx)),
            ModuleCatalog.entry("test/http-pool",
                "com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule$PoolModule", ctx -> new PoolModule(ctx)));
    }
}
