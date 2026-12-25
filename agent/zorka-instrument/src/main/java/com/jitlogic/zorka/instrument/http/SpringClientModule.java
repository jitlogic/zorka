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
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Iterator;

/**
 * Spring's client requests (Module {@code http/spring-client}): {@code ClientHttpRequest.execute()} of RestTemplate
 * and RestClient ({@code SPRING_WEB_HTTP_CLIENT}), the outer client begin point of the HTTP span model in Probe Group
 * {@code http.client}. Wrappers ({@code InterceptingClientHttpRequest}, {@code BufferingClientHttpRequestWrapper}) and
 * the factory's wire client are inner.
 *
 * <p>A request a {@code ClientHttpRequestInterceptor} makes itself on the calling thread (a token request, say) is no
 * part of the outer one. Everything {@code InterceptingClientHttpRequest#executeInternal} runs is interceptor code
 * ({@code SPRING_WEB_HTTP_INTERCEPT} sets the outer request aside) except the end of the chain, which sends the
 * application's own request, each retry again ({@code SPRING_WEB_HTTP_CHAIN_END} puts it back): {@code execute} of
 * {@code RequestExecution} or {@code InterceptingRequestExecution}, depending on the version, without a next
 * interceptor up to Framework 6, {@code EndOfChainRequestExecution#execute} from 7.</p>
 */
public class SpringClientModule extends AgentModule {

    private static final String INTERCEPTING = "org.springframework.http.client.InterceptingClientHttpRequest";
    /** The end of the chain from Framework 7: it only sends, and has no {@code iterator}. */
    private static final String END_OF_CHAIN = "$EndOfChainRequestExecution";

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

        // Entry and exit processors on both ways out, so that ON_SUBMIT runs after the method, not at its entry.
        SpyProcessor noop = rec -> rec;
        http.clientGroup().add(
            spy.instrument("SPRING_WEB_HTTP_INTERCEPT")
                .onEnter(http.interceptorsBegin())
                .onReturn(noop)
                .onError(noop)
                .onSubmit(http.slotRestore())
                .include(spy.byMethod(0, INTERCEPTING, "executeInternal", null)),
            spy.instrument("SPRING_WEB_HTTP_CHAIN_END")
                .onEnter(spy.fetchArg("THIS", 0), chainEnd(dyn, http.chainEndBegin()))
                .onReturn(noop)
                .onError(noop)
                .onSubmit(http.slotRestore())
                // up to Framework 6 the chain calls the next interceptor, and sends when there is none
                .include(spy.byMethod(0, INTERCEPTING + "$RequestExecution", "execute", null),
                    spy.byMethod(0, INTERCEPTING + "$InterceptingRequestExecution", "execute", null),
                    spy.byMethod(0, INTERCEPTING + END_OF_CHAIN, "execute", null)));
    }

    /**
     * Runs {@code switchBack} unless the execution in {@code THIS} still has an interceptor to call. An unreadable
     * {@code iterator} counts as the end of the chain.
     */
    private static SpyProcessor chainEnd(final Dyn dyn, final SpyProcessor switchBack) {
        return rec -> {
            Object execution = rec.get("THIS");
            // the Framework 7 class has no iterator, and Dyn warns on a missing field
            if (execution != null && !execution.getClass().getName().endsWith(END_OF_CHAIN)) {
                Object iterator = dyn.field(execution, "iterator");
                if (iterator instanceof Iterator && ((Iterator<?>) iterator).hasNext()) {
                    return rec;
                }
            }
            return switchBack.process(rec);
        };
    }

    /**
     * Status and response headers without I/O: a {@code BufferingClientHttpResponseWrapper} is unwrapped; a
     * {@code SimpleClientHttpResponse} is never asked (its status getter reads the connection: the status the
     * {@code HttpURLConnection} Probe reported is used); any other response gives {@code getRawStatusCode()} (up to
     * Framework 6) or {@code getStatusCode().value()}.
     */
    private static SpyProcessor response(final Dyn dyn, final boolean headers) {
        final DynView<Object> rawStatus = dyn.pathView("rawStatusCode");
        final DynView<Object> status = dyn.pathView("statusCode", "value");
        final DynView<Object> respHeaders = dyn.pathView("headers");
        return rec -> {
            Object resp = rec.get(HttpModule.F_RESP);
            if (resp != null && resp.getClass().getName().endsWith(".BufferingClientHttpResponseWrapper")) {
                resp = dyn.field(resp, "response");
            }
            if (resp == null || resp.getClass().getName().endsWith(".SimpleClientHttpResponse")) {
                return rec;
            }
            Object st = rawStatus.of(resp);
            if (st == null) {
                st = status.of(resp);
            }
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st.toString());
            }
            if (headers) {
                rec.put("HDR_IN", respHeaders.of(resp));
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
            Object v = carrier != null ? dyn.as(HttpHeadersView.class, carrier).getFirst(name) : null;
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "set", name, value);
        }
    }
}
