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

import java.io.FileNotFoundException;
import java.net.URLConnection;
import java.util.Optional;

/**
 * The JDK's HTTP clients (Module {@code http/jdk-client}), Probe Group {@code http.client}:
 * <ul>
 *   <li>{@code HttpURLConnection} ({@code sun.net.www.protocol.http.HttpURLConnection}): a keyed client request per
 *       connection, begun by the first of {@code connect} (for https the one of
 *       {@code sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection}), {@code getOutputStream},
 *       {@code getInputStream} and ended
 *       at the outermost {@code getInputStream} exit or at {@code disconnect}; inside an open client request the
 *       connection is claimed for it and reports status and redirects to it;</li>
 *   <li>{@code java.net.http.HttpClient} (JDK 11+): {@code send} is a wire begin point; {@code sendAsync} is a keyed
 *       request under its {@code MultiExchange}, ended by its final response or its failure; the trace context goes
 *       into each attempt's request ({@code MultiExchange.requestFilters}).</li>
 * </ul>
 * Reading internal members ({@code responseCode}, {@code multi}, {@code request}, {@code setSystemHeader}) needs the
 * module opens the agent makes at start on Java 9+.
 */
public class JdkClientModule extends AgentModule {

    static final String HUC = "sun.net.www.protocol.http.HttpURLConnection";
    /** Base of the https delegate connection: overrides {@code connect()} and never calls the http one. */
    static final String HUCS = "sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection";
    static final String HTTP_CLIENT = "java.net.http.HttpClient";
    static final String MULTI_EXCHANGE = "jdk.internal.net.http.MultiExchange";
    static final String RESPONSE_IMPL = "jdk.internal.net.http.HttpResponseImpl";

    /** Re-entry guard of {@code getInputStream}: it calls itself through {@code getResponseCode}. */
    static final String HUC_GUARD = "http.client.huc";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String ONE = "ONE";
    private static final String CHAIN = "CHAIN";
    private static final String VER = "VER";

    private final Dyn dyn;

    public JdkClientModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        ctx.config().obsolete("jvm.httpclient.trace", "use http.client.instrument");
        dyn = ctx.dyn();
        urlConnection(http);
        httpClient(http);
    }

    // HttpURLConnection

    private void urlConnection(HttpModule http) {
        Spy spy = ctx.spy();
        CarrierAccess props = new RequestProperties();
        SpyProcessor status = hucStatus();
        http.clientGroup().add(
            spy.instrument("JDK_HUC_BEGIN")
                .onEnter(spy.fetchArg(THIS, 0), hucRequest(), http.asyncClientBegin(THIS, THIS, props))
                .include(spy.byMethod(0, HUC, "connect", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, HUCS, "connect", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, HUC, "getOutputStream", null, Spy.SM_NOARGS)),
            spy.instrument("JDK_HUC_INPUT")
                .onEnter(spy.fetchArg(THIS, 0), hucRequest(), http.asyncClientBegin(THIS, THIS, props))
                .onReturn(status)
                .onError(spy.fetchError(HttpModule.F_EX), status, httpErrorStatus())
                .onSubmit(http.asyncClientEnd(THIS, HttpModule.F_STATUS, HttpModule.F_EX))
                .include(spy.byMethod(0, HUC, "getInputStream", null, Spy.SM_NOARGS))
                .guard(HUC_GUARD),
            spy.instrument("JDK_HUC_REDIRECT")
                .onEnter(spy.fetchArg(THIS, 0))
                .onReturn(spy.fetchRetVal("FOLLOWED"), followed(), http.clientResends(THIS, ONE, false))
                .include(spy.byMethod(0, HUC, "followRedirect0", "boolean")),
            spy.instrument("JDK_HUC_DISCONNECT")
                .onEnter(spy.fetchArg(THIS, 0), status, http.asyncClientEnd(THIS, HttpModule.F_STATUS, null))
                .include(spy.byMethod(0, HUC, "disconnect", "void", Spy.SM_NOARGS)));
    }

    /** {@code METHOD} and {@code URL} of the connection in {@code THIS}. */
    private static SpyProcessor hucRequest() {
        return rec -> {
            Object c = rec.get(THIS);
            if (c instanceof java.net.HttpURLConnection) {
                rec.put(HttpModule.F_METHOD, ((java.net.HttpURLConnection) c).getRequestMethod());
                rec.put(HttpModule.F_URL, ((URLConnection) c).getURL());
            }
            return rec;
        };
    }

    /** {@code STATUS}: the protected field {@code responseCode} of the connection when set (no I/O, no re-entry). */
    private SpyProcessor hucStatus() {
        return rec -> {
            Object code = dyn.field(rec.get(THIS), "responseCode");
            if (code instanceof Integer && (Integer) code > 0) {
                rec.put(HttpModule.F_STATUS, code);
            }
            return rec;
        };
    }

    /** A {@code FileNotFoundException} for a status of 400 or more is that status, not a transport error. */
    private static SpyProcessor httpErrorStatus() {
        return rec -> {
            Object st = rec.get(HttpModule.F_STATUS);
            if (rec.get(HttpModule.F_EX) instanceof FileNotFoundException && st instanceof Integer
                && (Integer) st >= 400) {
                rec.remove(HttpModule.F_EX);
            }
            return rec;
        };
    }

    /** Puts 1 into {@code ONE} when {@code followRedirect0} returned true; drops the record otherwise. */
    private static SpyProcessor followed() {
        return rec -> {
            if (!Boolean.TRUE.equals(rec.get("FOLLOWED"))) {
                return null;
            }
            rec.put(ONE, 1);
            return rec;
        };
    }

    /**
     * Request properties of a {@code URLConnection} ({@code getRequestProperty}, {@code setRequestProperty}); both
     * throw once the connection is connected, and the agent then skips the carrier.
     */
    static final class RequestProperties implements CarrierAccess {
        @Override
        public String get(Object carrier, String name) {
            return carrier instanceof URLConnection ? ((URLConnection) carrier).getRequestProperty(name) : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            if (carrier instanceof URLConnection) {
                ((URLConnection) carrier).setRequestProperty(name, value);
            }
        }
    }

    // java.net.http.HttpClient

    private void httpClient(HttpModule http) {
        Spy spy = ctx.spy();
        CarrierAccess headers = new JdkHeaders(dyn);
        http.clientGroup().add(
            spy.instrument("JDK_HTTP_CLIENT_SEND")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), jdkRequest(HttpModule.F_REQ),
                    http.wireBegin(HttpModule.F_REQ, headers, true))
                .onReturn(spy.fetchRetVal(HttpModule.F_RESP), jdkResponse(HttpModule.F_RESP),
                    http.clientResends(null, CHAIN, true),
                    http.clientAttr(null, "network.protocol.version", VER))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.bySuperclassAndMethod(HTTP_CLIENT, "send"))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("JDK_HTTP_CLIENT_BEGIN")
                .onEnter(spy.fetchArg(THIS, 0), multiRequest(), http.asyncClientBegin(THIS, null, null))
                .include(spy.byMethod(0, MULTI_EXCHANGE, "responseAsync", null)),
            spy.instrument("JDK_HTTP_CLIENT_INJECT")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg("ATTEMPT", 1), http.injectClaimed(THIS, "ATTEMPT", headers))
                .include(spy.byMethod(0, MULTI_EXCHANGE, "requestFilters", null)),
            spy.instrument("JDK_HTTP_CLIENT_FILTERS")
                .onEnter(spy.fetchArg(THIS, 0))
                .onReturn(spy.fetchRetVal("NEXT"), (SpyProcessor) rec -> rec.get("NEXT") == null ? rec : null,
                    http.clientLastResponse(THIS))
                .include(spy.byMethod(0, MULTI_EXCHANGE, "responseFilters", null)),
            spy.instrument("JDK_HTTP_CLIENT_RESPONSE")
                .onReturn(spy.fetchArg(HttpModule.F_RESP, 0), spy.fetchArg("EXCHANGE", 5), exchangeKey(),
                    jdkResponse(HttpModule.F_RESP),
                    http.clientResends(KEY, CHAIN, true),
                    http.clientAttr(KEY, "network.protocol.version", VER),
                    http.clientResponse(KEY, HttpModule.F_STATUS))
                .include(spy.byMethod(0, RESPONSE_IMPL, "<init>", null)),
            spy.instrument("JDK_HTTP_CLIENT_FAIL")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(HttpModule.F_EX, 1))
                .onReturn(spy.fetchRetVal("CF"), (SpyProcessor) rec -> rec.get("CF") != null ? rec : null,
                    http.asyncClientEnd(THIS, null, HttpModule.F_EX))
                .include(spy.byMethod(0, MULTI_EXCHANGE, "getExceptionalCF", null)));
    }

    /** {@code METHOD} and {@code URL} of the {@code HttpRequest} in {@code field}. */
    private SpyProcessor jdkRequest(final String field) {
        return rec -> {
            Object req = rec.get(field);
            if (req != null) {
                rec.put(HttpModule.F_METHOD, dyn.call(req, "method"));
                rec.put(HttpModule.F_URL, dyn.call(req, "uri"));
            }
            return rec;
        };
    }

    /** {@code METHOD} and {@code URL} of the user request of the {@code MultiExchange} in {@code THIS}. */
    private SpyProcessor multiRequest() {
        final SpyProcessor req = jdkRequest(HttpModule.F_REQ);
        return rec -> {
            rec.put(HttpModule.F_REQ, dyn.field(rec.get(THIS), "request"));
            return req.process(rec);
        };
    }

    /** {@code KEY}: the {@code MultiExchange} ({@code multi}) of the {@code Exchange} in {@code EXCHANGE}. */
    private SpyProcessor exchangeKey() {
        return rec -> {
            rec.put(KEY, dyn.field(rec.get("EXCHANGE"), "multi"));
            return rec;
        };
    }

    /**
     * Of the {@code HttpResponse} in {@code field}: {@code STATUS} ({@code statusCode()}), {@code VER}
     * ({@code network.protocol.version} of {@code version()}) and {@code CHAIN} (length of the
     * {@code previousResponse()} chain: the redirects followed).
     */
    private SpyProcessor jdkResponse(final String field) {
        return rec -> {
            Object resp = rec.get(field);
            if (resp == null) {
                return rec;
            }
            Object st = dyn.call(resp, "statusCode");
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st);
            }
            String ver = protocolVersion(dyn.call(resp, "version"));
            if (ver != null) {
                rec.put(VER, ver);
            }
            int n = 0;
            for (Object r = previous(resp); r != null && n < 100; r = previous(r)) {
                n++;
            }
            rec.put(CHAIN, n);
            return rec;
        };
    }

    private Object previous(Object resp) {
        Object o = dyn.call(resp, "previousResponse");
        return o instanceof Optional ? ((Optional<?>) o).orElse(null) : null;
    }

    /** @return {@code 1.1} for {@code HTTP_1_1}, {@code 2} for {@code HTTP_2}, else null */
    static String protocolVersion(Object version) {
        String v = version != null ? version.toString() : null;
        return "HTTP_1_1".equals(v) ? "1.1" : "HTTP_2".equals(v) ? "2" : null;
    }

    /**
     * Headers of a JDK {@code HttpRequest}: read through {@code headers().firstValue(name)} (the application's
     * headers, case-insensitive), written with {@code HttpRequestImpl.setSystemHeader} (an attempt's request).
     */
    static final class JdkHeaders implements CarrierAccess {
        private final Dyn dyn;

        JdkHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(dyn.call(carrier, "headers"), "firstValue", name);
            Object s = v instanceof Optional ? ((Optional<?>) v).orElse(null) : null;
            return s != null ? s.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "setSystemHeader", name, value);
        }
    }
}
