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

package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Map;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Undertow request tracing and metrics (Module {@code servers/undertow}): {@code UNDERTOW_HTTP_2} on
 * {@code Connectors.executeRootHandler}, a server begin point of the HTTP span model with the request fields of the
 * {@code HttpServerExchange}, registered through the Probe Group {@code http.server} ({@code http.server.instrument};
 * the former switch {@code http.instrument.undertow} is obsolete). Parameters, cookies and headers of the exchange
 * are copied declaratively ({@code AttrCopy}).
 */
public class UndertowModule extends AgentModule {

    private static final String EXCH = "EXCH";

    public UndertowModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);

        ctx.config().obsolete("http.instrument.undertow", "use http.server.instrument");
        instrument(http);
    }

    private void instrument(HttpModule http) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("UNDERTOW_HTTP_2")
            .onEnter(spy.fetchArg(EXCH, 1),
                exchangeRequest(ctx.dyn()),
                http.serverBegin(EXCH, new ExchangeHeaders(ctx.dyn())))
            .onReturn(spy.format(F_STATUS, "${EXCH.responseCode}"))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${EXCH.responseCode}"))
            .onSubmit(
                http.serverEnd(),
                spy.get("USER", EXCH, "securityContext", "authenticatedAccount", "principal", "name"),
                http.trace() ? spy.subchain(
                    tracer.attr("enduser.id", "USER"),
                    http.cookies() ? cookies(http, spy, tracer) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(headers("requestHeaders"), true)) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(headers("responseHeaders"), false)) : null,
                    http.params() ? tracer.copyAttrs(http.paramCopy(AttrCopy.map(EXCH, "queryParameters"))) : null
                ) : null,
                http.redirQualifier() != null ? redirect(ctx.dyn(), http) : null,
                http.redirQualifier(),
                http.tagsChain())
            .include(spy.byMethod(0, "io.undertow.server.Connectors", "executeRootHandler", (String) null))
            .guard(HttpModule.SERVER_GUARD));
    }

    /** The server fields of {@link HttpModule} from the exchange in {@code EXCH}. */
    private static SpyProcessor exchangeRequest(final Dyn dyn) {
        return rec -> {
            Object x = rec.get(EXCH);
            if (x != null) {
                put(rec, HttpModule.F_METHOD, dyn.get(x, "requestMethod"));
                put(rec, HttpModule.F_URI, dyn.get(x, "requestURI"));
                put(rec, HttpModule.F_SCHEME, dyn.get(x, "requestScheme"));
                put(rec, HttpModule.F_HOST, dyn.get(x, "hostName"));
                Object port = dyn.get(x, "hostPort");
                if (port instanceof Number) {
                    rec.put(HttpModule.F_PORT, port);
                }
                put(rec, HttpModule.F_PROTO, dyn.get(x, "protocol"));
                UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, dyn.get(x, "requestHeaders"));
                put(rec, HttpModule.F_UA, hm != null ? hm.getFirst("User-Agent") : null);
                Object size = dyn.get(x, "requestContentLength");
                if (size instanceof Number) {
                    rec.put(HttpModule.F_REQ_SIZE, size);
                }
            }
            return rec;
        };
    }

    private static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value.toString());
        }
    }

    /** Read-only carrier over the request headers of an exchange ({@code UndertowHeaderMap} view). */
    private static final class ExchangeHeaders implements CarrierAccess {
        private final Dyn dyn;

        ExchangeHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, dyn.get(carrier, "requestHeaders"));
            return hm != null ? hm.getFirst(name) : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            // read-only
        }
    }

    /** Header names are {@code HttpString}s; they go to {@code get} as they are. */
    private static AttrCopy headers(String map) {
        return AttrCopy.named("headerNames", "get", EXCH, map);
    }

    /** Request and response cookies of the exchange. */
    private SpyProcessor cookies(HttpModule http, Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs(EXCH, "requestCookies"), true)),
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs(EXCH, "responseCookies"), false)));
    }

    /** {@code REDIRECT} from the first {@code Location} value. */
    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, dyn.get(rec.get(EXCH), "responseHeaders"));
            http.location(rec, hm != null ? hm.getFirst("Location") : null);
            return rec;
        };
    }
}
