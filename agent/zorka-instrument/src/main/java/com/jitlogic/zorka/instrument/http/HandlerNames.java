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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.instrument.TypeCheck;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code code.function.name} of the handlers of Spring MVC, WebFlux and Jersey: bean class and method name. {@code of}
 * also names the Feign interface and method of a client Span ({@code spring/cloud/FeignProbes}), Redis listener methods
 * ({@code RedisListenerProbes}) and Spring Integration gateway methods ({@code spring/integration/GatewayProbes}).
 */
public final class HandlerNames {

    private static final TypeCheck HANDLER_METHOD = TypeCheck.of("org.springframework.web.method.HandlerMethod");

    /** The joined names of a bean class by method name: strings only, so that no class is kept alive. */
    private static final ClassValue<ConcurrentHashMap<String, String>> NAMES =
        new ClassValue<ConcurrentHashMap<String, String>>() {
            @Override
            protected ConcurrentHashMap<String, String> computeValue(Class<?> type) {
                return new ConcurrentHashMap<String, String>(4);
            }
        };

    private final Dyn dyn;
    private final DynView<HandlerMethodView> handlerMethod;

    public HandlerNames(Dyn dyn) {
        this.dyn = dyn;
        this.handlerMethod = dyn.view(HandlerMethodView.class);
    }

    /**
     * @return {@code <bean class>.<method>} of Spring's {@code HandlerMethod}, or of any handler that has a
     *         {@code beanType} and a {@code method}; null for others, such as functional handlers
     */
    public String functionName(Object handler) {
        Object type;
        Object method;
        if (HANDLER_METHOD.is(handler)) {
            HandlerMethodView v = handlerMethod.of(handler);
            type = v.getBeanType();
            method = v.getMethod();
        } else {
            type = dyn.get(handler, "beanType");
            method = type != null ? dyn.get(handler, "method") : null;
        }
        if (!(type instanceof Class) || !(method instanceof Method)) {
            return null;
        }
        return of((Class<?>) type, (Method) method);
    }

    /** @return {@code <class>.<method>}: one String per handler, shared by all its requests */
    public static String of(Class<?> type, Method method) {
        ConcurrentHashMap<String, String> names = NAMES.get(type);
        String m = method.getName();
        String name = names.get(m);
        if (name == null) {
            name = type.getName() + "." + m;
            names.put(m, name);
        }
        return name;
    }
}
