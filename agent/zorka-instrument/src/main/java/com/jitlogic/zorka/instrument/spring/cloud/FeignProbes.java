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
package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.HandlerNames;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * OpenFeign (feign-core 12.5 to 13.17): Probe {@code FEIGN_CLIENT} makes {@code feign.Client.execute} of every
 * implementing class an outer client begin point (guard {@code http.client}). A Feign request has only read-only
 * headers, so there is no carrier: the wire client beneath injects the trace context and counts the attempts. A client
 * around another one (LoadBalancer) is one Span; each retry of Feign's {@code Retryer} is another call of
 * {@code execute} and so a Span of its own.
 */
final class FeignProbes {

    private static final String FUNCTION_NAME = "code.function.name";

    private static final String F_REQUEST = "FEIGN_REQ";
    private static final String F_RESPONSE = "FEIGN_RSP";
    private static final String F_FUNCTION = "FEIGN_FUNCTION";

    private final Spy spy;
    private final Dyn dyn;
    private final HttpModule http;

    FeignProbes(ModuleContext ctx, HttpModule http) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.http = http;
    }

    void register(ProbeGroup group) {
        // the types leave out the async execute() of feign.http2client.Http2Client, which is Client and AsyncClient
        group.add(spy.instrument("FEIGN_CLIENT")
            .include(spy.byAnyInterfaceAndMethod(0, "feign.Client", "execute", "feign.Response", "feign.Request"))
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(spy.fetchArg(F_REQUEST, 1), request(), http.clientBegin(null, null))
            .onReturn(http.clientAttr(null, FUNCTION_NAME, F_FUNCTION), spy.fetchRetVal(F_RESPONSE), status())
            .onError(spy.fetchError(HttpModule.F_EX), http.clientAttr(null, FUNCTION_NAME, F_FUNCTION))
            .onSubmit(http.clientEnd()));
    }

    /** {@code METHOD}, {@code URL} and the function name of the request in {@code FEIGN_REQ}. */
    private SpyProcessor request() {
        return rec -> {
            Object request = rec.get(F_REQUEST);
            Object method = dyn.call(request, "httpMethod");
            if (method instanceof Enum) {
                rec.put(HttpModule.F_METHOD, ((Enum<?>) method).name());
            }
            rec.put(HttpModule.F_URL, dyn.call(request, "url"));
            putFunction(rec, dyn.call(request, "requestTemplate"));
            return rec;
        };
    }

    /**
     * The Feign interface and its method, from the request's template: the interface the client was built for, else the
     * one that declares the method. A request built by hand has no template, or one without metadata: no name.
     */
    private void putFunction(Map<String, Object> rec, Object template) {
        Object method = dyn.call(dyn.call(template, "methodMetadata"), "method");
        if (method instanceof Method) {
            Object type = dyn.call(dyn.call(template, "feignTarget"), "type");
            Class<?> owner = type instanceof Class ? (Class<?>) type : ((Method) method).getDeclaringClass();
            rec.put(F_FUNCTION, HandlerNames.of(owner, (Method) method));
        }
    }

    private SpyProcessor status() {
        return rec -> {
            rec.put(HttpModule.F_STATUS, dyn.call(rec.get(F_RESPONSE), "status"));
            return rec;
        };
    }
}
