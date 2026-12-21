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
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * Spring's client requests (Module {@code http/spring-client}): {@code ClientHttpRequest.execute()} of RestTemplate
 * and RestClient ({@code SPRING_WEB_HTTP_CLIENT}), the outer client begin point of the HTTP span model in Probe Group
 * {@code http.client}. Wrappers ({@code InterceptingClientHttpRequest}, {@code BufferingClientHttpRequestWrapper}) and
 * the factory's wire client are inner.
 */
public class SpringClientModule extends AgentModule {

    /** Response field: the response as unwrapped, null for a response whose status needs I/O. */

    public SpringClientModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        ModuleConfig cfg = ctx.config();
        cfg.obsolete("spring.http.client", "use http.client.instrument");
        cfg.obsolete("spring.http.client.trace", "use http.trace");
        cfg.obsolete("spring.http.client.trace.time", "use http.trace.time");

        Spy spy = ctx.spy();
        Dyn dyn = ctx.dyn();
        HttpHeadersCarrier headers = new HttpHeadersCarrier(dyn);
        // Null slots are skipped by the agent.
        http.clientGroup().add(spy.instrument("SPRING_WEB_HTTP_CLIENT")
            .onEnter(spy.fetchArg(HttpModule.F_REQ, 0),
                spy.get("HDR_OUT", HttpModule.F_REQ, "headers"),
                spy.format(HttpModule.F_METHOD, "${REQ.method}"),
                spy.get(HttpModule.F_URL, HttpModule.F_REQ, "URI"),
                http.clientBegin("HDR_OUT", headers))
            .onReturn(spy.fetchRetVal(HttpModule.F_RESP),
                response(dyn, http.headers()),
                http.headerAttrs("HDR_OUT", headers, true),
                http.headerAttrs("HDR_IN", headers, false))
            .onError(spy.fetchError(HttpModule.F_EX))
            .onSubmit(http.clientEnd())
            .include(spy.byAnyInterfaceAndMethod(0, "org.springframework.http.client.ClientHttpRequest", "execute",
                null, Spy.SM_NOARGS))
            .guard(HttpModule.CLIENT_GUARD));
    }

    /**
     * Status and response headers without I/O: a {@code BufferingClientHttpResponseWrapper} is unwrapped; a
     * {@code SimpleClientHttpResponse} is never asked (its status getter reads the connection: the status the
     * {@code HttpURLConnection} Probe reported is used); any other response gives {@code getRawStatusCode()} (up to
     * Framework 6) or {@code getStatusCode().value()}.
     */
    private static SpyProcessor response(final Dyn dyn, final boolean headers) {
        return rec -> {
            Object resp = rec.get(HttpModule.F_RESP);
            if (resp != null && resp.getClass().getName().endsWith(".BufferingClientHttpResponseWrapper")) {
                resp = dyn.field(resp, "response");
            }
            if (resp == null || resp.getClass().getName().endsWith(".SimpleClientHttpResponse")) {
                return rec;
            }
            Object st = dyn.get(resp, "rawStatusCode");
            if (st == null) {
                st = dyn.get(resp, "statusCode", "value");
            }
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st.toString());
            }
            if (headers) {
                rec.put("HDR_IN", dyn.get(resp, "headers"));
            }
            return rec;
        };
    }

    /**
     * Spring's {@code HttpHeaders} through {@code getFirst(String)} (case-insensitive) and {@code set(String, String)}
     * only: on Framework 7 it is no {@code Map}, so it is never iterated. Also the carrier of WebClient's requests
     * ({@code libs/webclient}).
     */
    public static final class HttpHeadersCarrier implements CarrierAccess {
        private final Dyn dyn;

        public HttpHeadersCarrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(carrier, "getFirst", name);
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "set", name, value);
        }
    }
}
