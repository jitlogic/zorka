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
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Collection;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * The Jetty HTTP client 11, 12.0 and 12.1 (Module {@code http/jetty-client}), Probe Group {@code http.client}; Jetty
 * 12 moved the API from {@code org.eclipse.jetty.client.api} to {@code org.eclipse.jetty.client}, so every hook is
 * registered for both:
 * <ul>
 *   <li>{@code Request.send()} is a wire begin point that injects into the request ({@code headers(Consumer)}); the
 *       listener of its internal {@code send(listener)} is claimed for it;</li>
 *   <li>{@code Request.send(CompleteListener)} is a keyed request under the listener (an Async Span, or a claim
 *       under an outer begin point such as Spring's {@code JettyClientHttpRequestFactory}), ended where Jetty notifies
 *       that listener of the completion: 11 {@code ResponseNotifier.notifyComplete(listener, result)}, 12
 *       {@code ResponseListeners.notifyComplete(listener, result)} (listeners are often lambdas, which cannot be
 *       instrumented). A follow-up sends a copy in the same conversation, off the caller's thread: a redirect (11
 *       and 12.0 with a null listener, 12.1 with a listener of its own) or an authentication re-send after a
 *       401/407 challenge ({@code AfterAuthenticationListener}). A {@code send(listener)} whose conversation already
 *       holds an exchange ({@code getExchanges()}; a fresh request's is empty) opens no request; the redirects
 *       followed (the conversation's {@code HttpRedirector.redirects}) are the resends of the original call;</li>
 *   <li>pool gauges of each {@code AbstractConnectionPool}, named by its destination's origin.</li>
 * </ul>
 */
public class JettyClientModule extends AgentModule {

    static final String NS11 = "org.eclipse.jetty.client.api.";
    static final String NS12 = "org.eclipse.jetty.client.";
    static final String POOL = "org.eclipse.jetty.client.AbstractConnectionPool";
    /** Conversation attribute: the number of redirects followed (11, 12.0, 12.1). */
    static final String REDIRECTS_ATTR = "org.eclipse.jetty.client.HttpRedirector.redirects";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String RESULT = "RESULT";
    private static final String VER = "VER";
    private static final String REDIRECTS = "REDIRECTS";
    private static final String NAME = "NAME";

    private final Dyn dyn;

    public JettyClientModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        calls(http);
        pool(http);
    }

    private void calls(HttpModule http) {
        Spy spy = ctx.spy();
        CarrierAccess headers = new JettyHeaders(dyn);
        http.clientGroup().add(
            spy.instrument("JETTY_CLIENT_SEND")
                .onEnter(spy.fetchArg(THIS, 0), request(), http.wireBegin(THIS, headers))
                .onReturn(spy.fetchRetVal(HttpModule.F_RESP), response(HttpModule.F_RESP), conversation(THIS),
                    http.clientResends(null, REDIRECTS, true),
                    http.clientAttr(null, "network.protocol.version", VER))
                .onError(spy.fetchError(HttpModule.F_EX), cause())
                .onSubmit(http.wireEnd())
                .include(send(spy, NS11, Spy.SM_NOARGS), send(spy, NS12, Spy.SM_NOARGS))
                .guard(HttpModule.WIRE_GUARD),
            spy.instrument("JETTY_CLIENT_SEND_ASYNC")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(KEY, 1), firstSend(THIS), request(),
                    http.asyncClientBegin(KEY, THIS, headers))
                .include(send(spy, NS11, NS11 + "Response$CompleteListener"),
                    send(spy, NS12, NS12 + "Response$CompleteListener")),
            complete(http, spy, "JETTY_CLIENT_11_COMPLETE", 1,
                spy.byMethod(0, "org.eclipse.jetty.client.ResponseNotifier", "notifyComplete", "void",
                    NS11 + "Response$CompleteListener", NS11 + "Result")),
            complete(http, spy, "JETTY_CLIENT_12_COMPLETE", 0,
                spy.byMethod(0, "org.eclipse.jetty.client.transport.ResponseListeners", "notifyComplete", "void",
                    NS12 + "Response$CompleteListener", NS12 + "Result")));
    }

    private static SpyMatcher send(Spy spy, String ns, String arg) {
        return spy.byAnyInterfaceAndMethod(0, ns + "Request", "send", null, arg);
    }

    /** The completion of one listener: {@code arg} is the listener's argument index (a static method: 0). */
    private com.jitlogic.zorka.api.SpyDefinition complete(HttpModule http, Spy spy, String name, int arg,
                                                          SpyMatcher matcher) {
        return spy.instrument(name)
            .onEnter(spy.fetchArg(KEY, arg), http.clientKey(KEY), spy.fetchArg(RESULT, arg + 1), result(),
                http.clientResends(KEY, REDIRECTS, true),
                http.clientAttr(KEY, "network.protocol.version", VER),
                http.asyncClientEnd(KEY, HttpModule.F_STATUS, HttpModule.F_EX))
            .include(matcher);
    }

    /** {@code METHOD} ({@code getMethod()}) and {@code URL} ({@code getURI()}) of the request in {@code THIS}. */
    private SpyProcessor request() {
        return rec -> {
            Object req = rec.get(THIS);
            Object m = dyn.call(req, "getMethod");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m.toString());
            }
            Object uri = dyn.call(req, "getURI");
            if (uri != null) {
                rec.put(HttpModule.F_URL, uri);
            }
            return rec;
        };
    }

    /** {@code STATUS} (above 0) and {@code VER} of the response in {@code field}. */
    private SpyProcessor response(final String field) {
        return rec -> {
            Object resp = rec.get(field);
            if (resp == null) {
                return rec;
            }
            Object st = dyn.call(resp, "getStatus");
            if (st instanceof Integer && (Integer) st > 0) {
                rec.put(HttpModule.F_STATUS, st);
            }
            String ver = protocolVersion(dyn.call(resp, "getVersion"));
            if (ver != null) {
                rec.put(VER, ver);
            }
            return rec;
        };
    }

    /** {@code REDIRECTS}: the redirects followed in the conversation of the request in {@code field}. */
    private SpyProcessor conversation(final String field) {
        return rec -> {
            Object n = dyn.call(dyn.call(rec.get(field), "getConversation"), "getAttribute", REDIRECTS_ATTR);
            if (n instanceof Number) {
                rec.put(REDIRECTS, n);
            }
            return rec;
        };
    }

    /**
     * Drops the record of a follow-up (redirect or authentication re-send): the conversation of the request in
     * {@code field} already holds an exchange.
     */
    private SpyProcessor firstSend(final String field) {
        return rec -> {
            Object exchanges = dyn.call(dyn.call(rec.get(field), "getConversation"), "getExchanges");
            return exchanges instanceof Collection && !((Collection<?>) exchanges).isEmpty() ? null : rec;
        };
    }

    /** {@code STATUS}, {@code VER}, {@code EX} and {@code REDIRECTS} of the {@code Result} in {@code RESULT}. */
    private SpyProcessor result() {
        final SpyProcessor resp = response(HttpModule.F_RESP);
        final SpyProcessor conv = conversation(HttpModule.F_REQ);
        return rec -> {
            Object result = rec.get(RESULT);
            rec.put(HttpModule.F_RESP, dyn.call(result, "getResponse"));
            rec.put(HttpModule.F_REQ, dyn.call(result, "getRequest"));
            Object failure = dyn.call(result, "getFailure");
            if (failure != null) {
                rec.put(HttpModule.F_EX, failure);
            }
            resp.process(rec);
            return conv.process(rec);
        };
    }

    /** {@code EX}: the cause of an {@code ExecutionException} (what a sync {@code send()} wraps). */
    private static SpyProcessor cause() {
        return rec -> {
            Object ex = rec.get(HttpModule.F_EX);
            if (ex instanceof ExecutionException && ((ExecutionException) ex).getCause() != null) {
                rec.put(HttpModule.F_EX, ((ExecutionException) ex).getCause());
            }
            return rec;
        };
    }

    private void pool(HttpModule http) {
        Spy spy = ctx.spy();
        HttpPoolGauges pools = new HttpPoolGauges(http.clientGroup().metrics())
            .active("activeConnectionCount").idle("idleConnectionCount").max("maxConnectionCount")
            .pending("destination", "queuedRequestCount");
        http.clientGroup().add(spy.instrument("JETTY_CLIENT_POOL")
            .onReturn(spy.fetchArg(THIS, 0), poolName(), pools.trackState(spy, THIS, NAME))
            .include(spy.byMethod(0, POOL, "<init>", null)));
    }

    /** {@code NAME}: the origin ({@code scheme://host:port}) of the pool's destination; none when unknown. */
    private SpyProcessor poolName() {
        return rec -> {
            Object origin = dyn.call(dyn.field(rec.get(THIS), "destination"), "getOrigin");
            Object name = origin != null ? dyn.call(origin, "asString") : null;
            if (name != null) {
                rec.put(NAME, name.toString());
            }
            return rec;
        };
    }

    /**
     * @return {@code network.protocol.version} of a Jetty {@code HttpVersion} ({@code HTTP/1.1}, {@code HTTP/2.0}…):
     *         {@code 1.0}, {@code 1.1}, else the major version ({@code 2}, {@code 3}); null for anything else
     */
    static String protocolVersion(Object version) {
        String v = version != null ? version.toString() : null;
        if (v == null || !v.startsWith("HTTP/")) {
            return null;
        }
        v = v.substring(5);
        if ("1.1".equals(v) || "1.0".equals(v)) {
            return v;
        }
        if (v.length() == 1 || v.length() == 3 && ".0".equals(v.substring(1))) {
            char c = v.charAt(0);
            return c >= '2' && c <= '9' ? String.valueOf(c) : null;
        }
        return null;
    }

    /**
     * Headers of a Jetty {@code Request}: read through {@code getHeaders().get(name)}, written through
     * {@code headers(Consumer)} with a consumer that {@code put}s the header into the request's
     * {@code HttpFields.Mutable}.
     */
    static final class JettyHeaders implements CarrierAccess {
        private final Dyn dyn;

        JettyHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(dyn.call(carrier, "getHeaders"), "get", name);
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, final String value) {
            final String n = name;
            dyn.callOrThrow(carrier, "headers", (Consumer<Object>) fields -> dyn.callOrThrow(fields, "put", n, value));
        }
    }
}
