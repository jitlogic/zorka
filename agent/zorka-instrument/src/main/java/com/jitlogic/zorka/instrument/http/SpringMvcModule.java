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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.lang.reflect.Method;

/**
 * Spring MVC data on the servlet {@code http} server Span (Module {@code http/spring-mvc}): the matched route and the
 * handler method, the exception a {@code HandlerExceptionResolver} resolved, and the view render. Three Probes on
 * {@code DispatcherServlet}, in Probe Group {@code http.server}, matched by class and method name only, so one
 * registration serves the {@code javax} and the {@code jakarta} Framework generations.
 *
 * <p>The Module has no request state, Span, metric or terminal event of its own: its Probes only call the thread
 * forms of {@link HttpModule}'s server-span setters, which reach the request bound by the server begin point; the
 * terminal event writes {@code http.route} and {@code error.type} and records the route label of the server
 * metric. Every processor catches {@code RuntimeException}: a value it cannot read is missing, never a failure of
 * the application's call.</p>
 */
public class SpringMvcModule extends AgentModule {

    static final String DISPATCHER = "org.springframework.web.servlet.DispatcherServlet";
    static final String BEST_MATCHING_PATTERN = "org.springframework.web.servlet.HandlerMapping.bestMatchingPattern";

    private static final String REQ = "REQ";
    private static final String RESP = "RESP";
    private static final String EX = "EX";
    private static final String CHAIN = "CHAIN";
    private static final String MV = "MV";

    private final HttpModule http;
    private final Dyn dyn;

    public SpringMvcModule(ModuleContext ctx) {
        super(ctx);
        http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        handler();
        exception();
        render();
    }

    /** {@code DispatcherServlet.getHandler}: the route and the handler method of the REQUEST dispatch. */
    private void handler() {
        Spy spy = ctx.spy();
        // Not a begin point: it runs inside the server Span, so it carries no guard.
        http.serverGroup().add(spy.instrument("SPRING_MVC_HANDLER")
            .onEnter(spy.fetchArg(REQ, 1))
            .onReturn(spy.fetchRetVal(CHAIN), handlerAttrs())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "getHandler", null)));
    }

    /** {@code DispatcherServlet.processHandlerException}: a 5xx the resolver resolved, or an exception it rethrew. */
    private void exception() {
        Spy spy = ctx.spy();
        http.serverGroup().add(spy.instrument("SPRING_MVC_EXCEPTION")
            .onEnter(spy.fetchArg(REQ, 1), spy.fetchArg(RESP, 2), spy.fetchArg(EX, 4))
            .onReturn(resolvedError())
            .onError(spy.fetchError("THROWN"), thrownError())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "processHandlerException", null)));
    }

    /** {@code DispatcherServlet.render}: the view name and the render duration. */
    private void render() {
        Spy spy = ctx.spy();
        http.serverGroup().add(spy.instrument("SPRING_MVC_RENDER")
            .onEnter(spy.fetchArg(MV, 1))
            .onSubmit(viewAttrs())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "render", null)));
    }

    private SpyProcessor handlerAttrs() {
        return rec -> {
            try {
                Object req = rec.get(REQ);
                Object chain = rec.get(CHAIN);
                if (chain == null || !dispatch(req, "REQUEST")) {
                    return rec;
                }
                Object pattern = dyn.call(req, "getAttribute", BEST_MATCHING_PATTERN);
                if (pattern != null) {
                    http.setServerRoute(pattern.toString());
                }
                Object handler = dyn.get(chain, "handler");
                Object type = dyn.get(handler, "beanType");
                Object method = dyn.get(handler, "method");
                if (type instanceof Class && method instanceof Method) {
                    http.setServerAttr("code.function.name",
                        ((Class<?>) type).getName() + "." + ((Method) method).getName());
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor resolvedError() {
        return rec -> {
            try {
                if (dispatch(rec.get(REQ), "REQUEST", "ASYNC")) {
                    Object status = dyn.call(rec.get(RESP), "getStatus");
                    if (status instanceof Number && ((Number) status).intValue() >= 500) {
                        http.setServerError(rec.get(EX));
                    }
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor thrownError() {
        return rec -> {
            try {
                if (dispatch(rec.get(REQ), "REQUEST", "ASYNC")) {
                    http.setServerError(rec.get("THROWN"));
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor viewAttrs() {
        return rec -> {
            try {
                String name = viewName(rec.get(MV));
                if (name != null) {
                    http.setServerAttr("spring.mvc.view.name", name);
                    Object t = rec.get("T");
                    if (t instanceof Number) {
                        http.setServerAttr("spring.mvc.view.render_duration", ((Number) t).longValue() / 1e9);
                    }
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    /** @return the view name, {@code redirect} or {@code forward} for those prefixes, else the View class name */
    private String viewName(Object mv) {
        Object name = dyn.get(mv, "viewName");
        if (name != null) {
            String s = name.toString();
            return s.startsWith("redirect:") ? "redirect" : s.startsWith("forward:") ? "forward" : s;
        }
        Object view = dyn.get(mv, "view");
        if (view != null) {
            String simple = view.getClass().getSimpleName();
            return simple.isEmpty() ? null : simple;
        }
        return null;
    }

    /** @return true when the request's dispatcher type is one of {@code types} (an unknown type is none) */
    private boolean dispatch(Object req, String... types) {
        String type = String.valueOf(dyn.get(req, "dispatcherType"));
        for (String t : types) {
            if (t.equals(type)) {
                return true;
            }
        }
        return false;
    }
}
