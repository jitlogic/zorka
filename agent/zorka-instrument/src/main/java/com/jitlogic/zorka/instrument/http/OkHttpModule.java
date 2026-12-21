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
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * OkHttp 4.x and 5.x (Module {@code http/okhttp}, package {@code okhttp3} in both), Probe Group {@code http.client}:
 * <ul>
 *   <li>{@code Call.execute()} of OkHttp's own {@code RealCall} ({@code okhttp3.internal.connection.RealCall}, on 4.0
 *       to 4.4 {@code okhttp3.RealCall}; never an application's {@code Call} decorating it: the
 *       attempts are keyed by {@code chain.call()}, always the {@code RealCall}) is a wire begin point that counts no
 *       attempt itself: standalone it owns a client Span,
 *       under an outer begin point (Spring's request factory) it is inner; either way the {@code Call} is claimed to
 *       that request;</li>
 *   <li>{@code RealCall.enqueue(Callback)} is a keyed request under the {@code Call} (an Async Span, or a claim under an
 *       outer begin point), ended at entry of the application's {@code Callback.onResponse} / {@code onFailure} for
 *       that {@code Call} (callbacks are hooked, never wrapped);</li>
 *   <li>each attempt (redirect follow-ups and retries re-enter it) is one {@code BridgeInterceptor.intercept}; the
 *       trace context goes into the network request it builds: the builder of its first {@code Request.newBuilder()}
 *       on that thread, OkHttp's own object (the application's {@code Request} is immutable and never replaced);</li>
 *   <li>pool gauges of each {@code ConnectionPool}: idle connections and all connections (no active count: OkHttp
 *       tells it only by iterating its connections).</li>
 * </ul>
 */
public class OkHttpModule extends AgentModule {

    static final String CALL = "okhttp3.Call";
    /** OkHttp's own {@code Call}: the one {@code chain.call()} of every attempt names (4.5+, 5.x). */
    static final String REAL_CALL = "okhttp3.internal.connection.RealCall";
    /** OkHttp's own {@code Call} of 4.0 to 4.4, before it moved to {@link #REAL_CALL}; hooked side by side. */
    static final String REAL_CALL_4_0 = "okhttp3.RealCall";
    static final String CALLBACK = "okhttp3.Callback";
    static final String REQUEST = "okhttp3.Request";
    static final String BRIDGE = "okhttp3.internal.http.BridgeInterceptor";
    static final String POOL = "okhttp3.ConnectionPool";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String RESP = "RESP";
    private static final String RET = "RET";
    private static final String VER = "VER";

    /** The {@code Call} of the attempt running on this thread until its first {@code newBuilder()}; else empty. */
    private final ThreadLocal<Object> armed = new ThreadLocal<Object>();

    private final Dyn dyn;

    public OkHttpModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        calls(http);
        pool(http);
    }

    private void calls(HttpModule http) {
        Spy spy = ctx.spy();
        CarrierAccess appHeaders = new OkRequestHeaders(dyn);
        CarrierAccess builderHeaders = new OkBuilderHeaders(dyn);
        http.clientGroup().add(
            spy.instrument("OKHTTP_EXECUTE")
                .onEnter(spy.fetchArg(THIS, 0), request(),
                    http.wireBegin(HttpModule.F_REQ, appHeaders, true, false), http.claimClient(THIS))
                .onReturn(spy.fetchRetVal(RESP), response(), http.clientAttr(null, "network.protocol.version", VER))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(0, REAL_CALL, "execute", null, Spy.SM_NOARGS),
                    spy.byMethod(0, REAL_CALL_4_0, "execute", null, Spy.SM_NOARGS))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("OKHTTP_ENQUEUE")
                .onEnter(spy.fetchArg(THIS, 0), request(), http.asyncClientBegin(THIS, HttpModule.F_REQ, appHeaders))
                .include(spy.byMethod(0, REAL_CALL, "enqueue", "void", CALLBACK),
                    spy.byMethod(0, REAL_CALL_4_0, "enqueue", "void", CALLBACK)),
            spy.instrument("OKHTTP_RESPONSE")
                .onEnter(spy.fetchArg(KEY, 1), http.clientKey(KEY), spy.fetchArg(RESP, 2), response(),
                    http.clientAttr(KEY, "network.protocol.version", VER),
                    http.asyncClientEnd(KEY, HttpModule.F_STATUS, null))
                .include(spy.byAnyInterfaceAndMethod(0, CALLBACK, "onResponse", "void", CALL, "okhttp3.Response")),
            spy.instrument("OKHTTP_FAILURE")
                .onEnter(spy.fetchArg(KEY, 1), http.clientKey(KEY), spy.fetchArg(HttpModule.F_EX, 2),
                    http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byAnyInterfaceAndMethod(0, CALLBACK, "onFailure", "void", CALL, "java.io.IOException")),
            spy.instrument("OKHTTP_ATTEMPT")
                .onEnter(spy.fetchArg("CHAIN", 1), chainCall(), http.clientKey(KEY), http.clientAttempt(KEY), arm())
                .onSubmit(disarm())
                .include(spy.byMethod(0, BRIDGE, "intercept", null, "okhttp3.Interceptor$Chain")),
            spy.instrument("OKHTTP_INJECT")
                .onReturn(spy.fetchRetVal(RET), armedKey(), http.injectIfAbsent(KEY, RET, builderHeaders))
                .include(spy.byMethod(0, REQUEST, "newBuilder", null, Spy.SM_NOARGS)));
    }

    /** {@code REQ} ({@code request()} of the call in {@code THIS}), its {@code METHOD} and {@code URL}. */
    private SpyProcessor request() {
        return rec -> {
            Object req = dyn.call(rec.get(THIS), "request");
            if (req == null) {
                return rec;
            }
            rec.put(HttpModule.F_REQ, req);
            Object m = dyn.call(req, "method");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m.toString());
            }
            Object url = dyn.call(req, "url");
            if (url != null) {
                rec.put(HttpModule.F_URL, url.toString());
            }
            return rec;
        };
    }

    /** {@code STATUS} ({@code code()}) and {@code VER} (of {@code protocol()}) of the {@code Response} in {@code RESP}. */
    private SpyProcessor response() {
        return rec -> {
            Object resp = rec.get(RESP);
            if (resp == null) {
                return rec;
            }
            Object st = dyn.call(resp, "code");
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st);
            }
            String ver = protocolVersion(dyn.call(resp, "protocol"));
            if (ver != null) {
                rec.put(VER, ver);
            }
            return rec;
        };
    }

    /** {@code KEY}: the call ({@code call()}) of the chain in {@code CHAIN}. */
    private SpyProcessor chainCall() {
        return rec -> {
            rec.put(KEY, dyn.call(rec.get("CHAIN"), "call"));
            return rec;
        };
    }

    /** Arms this thread with the call in {@code KEY}: its next {@code newBuilder()} is the attempt's. */
    private SpyProcessor arm() {
        return rec -> {
            armed.set(rec.get(KEY));
            return rec;
        };
    }

    /** Disarms this thread (the attempt ended, also by an exception, before any {@code newBuilder()}). */
    private SpyProcessor disarm() {
        return rec -> {
            armed.remove();
            return rec;
        };
    }

    /** Passes only the first {@code newBuilder()} of an armed thread, disarming it, with the call in {@code KEY}. */
    private SpyProcessor armedKey() {
        return rec -> {
            Object key = armed.get();
            if (key == null) {
                return null;
            }
            armed.remove();
            rec.put(KEY, key);
            return rec;
        };
    }

    private void pool(HttpModule http) {
        Spy spy = ctx.spy();
        HttpPoolGauges pools = new HttpPoolGauges(http.clientGroup().metrics())
            .idle("idleConnectionCount").count("connectionCount");
        http.clientGroup().add(spy.instrument("OKHTTP_POOL")
            .onReturn(spy.fetchArg(THIS, 0), pools.trackState(spy, THIS, null))
            .include(spy.byMethod(0, POOL, "<init>", null)));
    }

    /**
     * @return {@code network.protocol.version} of an OkHttp {@code Protocol} ({@code toString()} is its ALPN id):
     *         {@code 1.0}, {@code 1.1}, {@code 2} for {@code h2} and {@code h2_prior_knowledge}; null for any other
     */
    static String protocolVersion(Object protocol) {
        String p = protocol != null ? protocol.toString() : null;
        if ("http/1.1".equals(p)) {
            return "1.1";
        }
        if ("http/1.0".equals(p)) {
            return "1.0";
        }
        return "h2".equals(p) || "h2_prior_knowledge".equals(p) ? "2" : null;
    }

    /** The application's immutable {@code Request}: read through {@code header(name)}; never written. */
    static final class OkRequestHeaders implements CarrierAccess {
        private final Dyn dyn;

        OkRequestHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(carrier, "header", name);
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            // the application's request is never written
        }
    }

    /**
     * A {@code Request.Builder} of OkHttp's network request: read through its {@code headers} builder
     * ({@code get(name)}), written with {@code header(name, value)}.
     */
    static final class OkBuilderHeaders implements CarrierAccess {
        private final Dyn dyn;

        OkBuilderHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(dyn.field(carrier, "headers"), "get", name);
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "header", name, value);
        }
    }
}
