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
package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.http.HandlerNames;

import java.lang.reflect.Method;

/**
 * Probe {@code SI_GATEWAY}: {@code GatewayProxyFactoryBean.invoke}, the call of a method of a messaging gateway
 * interface. Every call is a Span with the interface and method; one that gets no reply in time (no result of a method
 * that has one, or {@code MessageTimeoutException}) is an error and one of {@code integration.gateway.timeouts}.
 */
final class GatewayProbes {

    private static final String FUNCTION = "code.function.name";
    /** The component's own type differs between versions: null in 6.x, {@code messaging-gateway-proxy} in 7.x. */
    private static final String TYPE = "gateway";
    private static final String INVOCATION = "INV";
    private static final String REPLY = "RET";
    /** Record field set when the method returns a value. */
    private static final String HAS_REPLY = "HAS_REPLY";

    private final Spy spy;
    private final Dyn dyn;
    private final Tracer tracer;
    private final SiObjects objects;
    private final DynView<SiGatewayView> gatewayView;

    GatewayProbes(ModuleContext ctx, SiObjects objects) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.tracer = ctx.tracer();
        this.objects = objects;
        this.gatewayView = dyn.view(SiGatewayView.class);
    }

    void register(ProbeGroup group) {
        group.add(spy.instrument("SI_GATEWAY")
            .include(spy.byMethod(0, "org.springframework.integration.gateway.GatewayProxyFactoryBean",
                "invoke", null, "org.aopalliance.intercept.MethodInvocation", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(SiObjects.THIS, 0), spy.fetchArg(INVOCATION, 1), method(),
                objects.component(), spy.put(SiObjects.COMPONENT_TYPE, TYPE), objects.begin(Tracer.DFK_COMPONENT),
                objects.trace() ? tracer.attr(FUNCTION, FUNCTION) : null)
            .onReturn(spy.fetchRetVal(REPLY), replied())
            .onError(spy.fetchError(SiObjects.ERROR), objects.errorType(), failed()));
    }

    /** The called method; drops the call of one that every object has. */
    private SpyProcessor method() {
        return rec -> {
            try {
                Object o = dyn.as(SiInvocationView.class, rec.get(INVOCATION)).getMethod();
                if (o instanceof Method) {
                    Method method = (Method) o;
                    if (method.getDeclaringClass() == Object.class) {
                        return null;
                    }
                    if (method.getReturnType() != void.class) {
                        rec.put(HAS_REPLY, Boolean.TRUE);
                    }
                    rec.put(FUNCTION, HandlerNames.of(namingClass(rec.get(SiObjects.THIS), method), method));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** The gateway interface of the proxy factory; the class that declares the method when that cannot be read. */
    private Class<?> namingClass(Object factory, Method method) {
        try {
            SiGatewayView view = gatewayView.of(factory);
            Object type = view != null ? view.getObjectType() : null;
            if (type instanceof Class) {
                return (Class<?>) type;
            }
        } catch (Throwable e) {
            // as without a type; a view lets the Errors of the application through
        }
        return method.getDeclaringClass();
    }

    private SpyProcessor replied() {
        return rec -> rec.containsKey(HAS_REPLY) && rec.get(REPLY) == null ? objects.replyTimeout(rec) : rec;
    }

    private SpyProcessor failed() {
        SpyProcessor failed = objects.failed();
        return rec -> SiObjects.isTimeout(rec) ? objects.replyTimeout(rec) : failed.process(rec);
    }
}
