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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;

import java.lang.reflect.Method;

/**
 * Spring WS 4.0–5.1 (Module {@code libs/springws}), Probes in the Probe Group {@code soap}
 * ({@link SoapModule#group()}). It begins no server Span: {@code SPRING_WS_ENDPOINT}
 * ({@code EndpointAdapter.invoke}) sets {@code rpc.service} and {@code rpc.method} (taken from the endpoint, never
 * from the SOAP message) and the endpoint's {@code error.type} on the {@code http} server Span of the servlet
 * container, and feeds {@code soap.server.request.duration}. {@code SPRING_WS_CLIENT} and
 * {@code SPRING_WS_CLIENT_MARSHAL} ({@code WebServiceTemplate}, every public variant funnels into them) are outer
 * client begin points (guard {@code http.client}) of {@code http}/{@code https} URIs: the one client Span of a SOAP
 * call, the message sender's wire client beneath adding its attributes and injecting the trace context. The SOAP
 * message is never read, and the Module reads no {@code soap.*} option.
 */
public class SpringWsModule extends AgentModule {

    static final String METHOD_ENDPOINT = "org.springframework.ws.server.endpoint.MethodEndpoint";

    private static final String EP = "EP";
    private static final String SERVICE = "SERVICE";
    private static final String METHOD = "METHOD";
    private static final String RPC_METHOD = "RPC_METHOD";

    private static final String TEMPLATE = "org.springframework.ws.client.core.WebServiceTemplate";
    private static final String CALLBACK = "org.springframework.ws.client.core.WebServiceMessageCallback";

    public SpringWsModule(ModuleContext ctx) {
        super(ctx);
        SoapModule soap = ctx.require(SoapModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        Spy spy = ctx.spy();
        CallMetric duration = soap.group().metrics().call("soap.server.request.duration", "s", "soap.server",
            "rpc.service", "rpc.method");

        // byAnyInterfaceAndMethod instruments every class of the hierarchy that declares invoke: the guard keeps an
        // adapter calling super.invoke from counting twice.
        soap.group().add(spy.instrument("SPRING_WS_ENDPOINT")
            .onEnter(spy.fetchArg(EP, 2), endpoint(http, ctx.dyn()))
            .onError(spy.fetchError(HttpModule.F_EX), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
                http.serverError(HttpModule.F_EX))
            .onSubmit(spy.callStats(duration, "T", SERVICE, METHOD))
            .include(spy.byAnyInterfaceAndMethod("org.springframework.ws.server.EndpointAdapter", "invoke"))
            .guard("springws.endpoint"));

        // Typed: the boolean sendAndReceive(String, callback, callback) delegates to this one and must not match.
        soap.group().add(spy.instrument("SPRING_WS_CLIENT")
                .onEnter(spy.fetchArg(HttpModule.F_URL, 1), httpUri(), spy.put(HttpModule.F_METHOD, "POST"),
                    http.clientBegin(null, null))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(0, TEMPLATE, "sendAndReceive", null, "java.lang.String", CALLBACK,
                    "org.springframework.ws.client.core.WebServiceMessageExtractor"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("SPRING_WS_CLIENT_MARSHAL")
                .onEnter(spy.fetchArg(HttpModule.F_URL, 1), httpUri(), spy.put(HttpModule.F_METHOD, "POST"),
                    http.clientBegin(null, null), spy.fetchArg(RPC_METHOD, 2), payloadClass(),
                    http.clientAttr(null, "rpc.method", RPC_METHOD))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd())
                .include(spy.byMethod(0, TEMPLATE, "marshalSendAndReceive", null, "java.lang.String",
                    "java.lang.Object", CALLBACK))
                .guard(HttpModule.CLIENT_GUARD));
    }

    /**
     * Drops the record unless the URI ({@code URL}) is a {@code String} of scheme {@code http} or {@code https}:
     * JMS, mail and XMPP transports stay plain Method Calls (the guard still holds for the call).
     */
    static SpyProcessor httpUri() {
        return rec -> {
            Object u = rec.get(HttpModule.F_URL);
            if (u instanceof String) {
                String s = (String) u;
                if (s.regionMatches(true, 0, "http:", 0, 5) || s.regionMatches(true, 0, "https:", 0, 6)) {
                    return rec;
                }
            }
            return null;
        };
    }

    /**
     * Replaces the request payload in {@code RPC_METHOD} by the simple name of its class; removes it for a null
     * payload or an empty name (an anonymous class). It always returns the record and never throws.
     */
    static SpyProcessor payloadClass() {
        return rec -> {
            Object payload = rec.remove(RPC_METHOD);
            try {
                String name = payload != null ? payload.getClass().getSimpleName() : null;
                if (name != null && !name.isEmpty()) {
                    rec.put(RPC_METHOD, name);
                }
            } catch (RuntimeException | LinkageError | InternalError e) {
                // the attribute left unset
            }
            return rec;
        };
    }

    /**
     * Puts the SOAP operation of the endpoint ({@code EP}) into {@code SERVICE} and {@code METHOD}: for a
     * {@code MethodEndpoint} the declaring class and the name of its method, for any other endpoint its class name and
     * {@code invoke}; and sets both on the thread's server Span, if one is open. It always returns the record and
     * never throws.
     */
    static SpyProcessor endpoint(final HttpModule http, final Dyn dyn) {
        return rec -> {
            try {
                Object ep = rec.get(EP);
                if (ep == null) {
                    return rec;
                }
                String service;
                String method;
                if (METHOD_ENDPOINT.equals(ep.getClass().getName())) {
                    Object m = dyn.call(ep, "getMethod");
                    if (!(m instanceof Method)) {
                        return rec;
                    }
                    service = ((Method) m).getDeclaringClass().getName();
                    method = ((Method) m).getName();
                } else {
                    service = ep.getClass().getName();
                    method = "invoke";
                }
                rec.put(SERVICE, service);
                rec.put(METHOD, method);
                if (http.serverActive()) {
                    http.setServerAttr("rpc.service", service);
                    http.setServerAttr("rpc.method", method);
                }
            } catch (RuntimeException | LinkageError e) {
                // the operation left unset; the application is not affected
            }
            return rec;
        };
    }
}
