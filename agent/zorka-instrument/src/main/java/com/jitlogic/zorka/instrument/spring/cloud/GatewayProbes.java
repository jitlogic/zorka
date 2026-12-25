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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.ExchangeView;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Optional;

/**
 * Spring Cloud Gateway (4.0.9 to 5.1.1): the id of the matched route as the attribute {@code gateway.route.id} of the
 * request's server Span, and the call metric {@code gateway.route.request.duration} by route id, which ends with the
 * request. There is no Span of its own, and {@code http.route} stays as the HTTP Modules set it: a route id is no URI
 * template. A request without a matched route gets neither.
 *
 * <ul>
 *   <li>{@code GATEWAY_WEBFLUX_ROUTE}: the route in the exchange when Gateway's handler starts to filter it;</li>
 *   <li>{@code GATEWAY_MVC_ROUTE}: the router function of Gateway Server MVC that matched. The id is read from its
 *       field: the request attribute that holds it is removed before {@code route} returns. Spring may ask the
 *       function more than once for a request; the last answer counts.</li>
 * </ul>
 */
final class GatewayProbes {

    private static final String ATTR = "gateway.route.id";
    /** Exchange attribute of the matched route ({@code ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR}). */
    private static final String ROUTE_ATTR =
        "org.springframework.cloud.gateway.support.ServerWebExchangeUtils.gatewayRoute";

    private static final String THIS = "THIS";
    private static final String EXCHANGE = "EXCHANGE";
    private static final String RET = "RET";

    private final Spy spy;
    private final Dyn dyn;
    private final HttpModule http;
    private final DynView<GatewayRouteView> routeView;
    private final DynView<Object> routeId;

    GatewayProbes(ModuleContext ctx, HttpModule http) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.http = http;
        this.routeView = dyn.view(GatewayRouteView.class);
        this.routeId = dyn.fieldView("routeId");
    }

    void register(ProbeGroup group) {
        CallMetric duration = group.metrics().call("gateway.route.request.duration", "s", "gateway.route", ATTR);
        group.add(spy.instrument("GATEWAY_WEBFLUX_ROUTE")
                .include(spy.byMethod(0, "org.springframework.cloud.gateway.handler.FilteringWebHandler", "handle",
                    null, "org.springframework.web.server.ServerWebExchange", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(EXCHANGE, 1), webFluxRoute(duration)),
            spy.instrument("GATEWAY_MVC_ROUTE")
                .include(spy.byMethod(0,
                    "org.springframework.cloud.gateway.server.mvc.handler.GatewayDelegatingRouterFunction", "route",
                    "java.util.Optional", "org.springframework.web.servlet.function.ServerRequest", Spy.SM_NOARGS))
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchRetVal(RET), mvcRoute(duration)));
    }

    private SpyProcessor webFluxRoute(CallMetric duration) {
        return rec -> {
            try {
                Object exchange = rec.get(EXCHANGE);
                ExchangeView view = dyn.as(ExchangeView.class, exchange);
                GatewayRouteView route = view != null ? routeView.of(view.getAttribute(ROUTE_ATTR)) : null;
                Object id = route != null ? idOf(route) : null;
                if (id instanceof String) {
                    Object key = http.webExchange(exchange);
                    http.setServerAttr(key, ATTR, id);
                    http.serverMetric(key, duration, (String) id);
                }
            } catch (RuntimeException e) {
                // a route that cannot be read is missing
            }
            return rec;
        };
    }

    /** The id of the route, or null when it cannot be read; a view lets the Errors of the application through. */
    private static Object idOf(GatewayRouteView route) {
        try {
            return route.getId();
        } catch (Throwable e) {
            return null;
        }
    }

    private SpyProcessor mvcRoute(CallMetric duration) {
        return rec -> {
            try {
                Object ret = rec.get(RET);
                Object id = ret instanceof Optional && ((Optional<?>) ret).isPresent()
                    ? routeId.of(rec.get(THIS)) : null;
                if (id instanceof String) {
                    http.setServerAttr(ATTR, id);
                    http.serverMetric(duration, (String) id);
                }
            } catch (RuntimeException e) {
                // a route that cannot be read is missing
            }
            return rec;
        };
    }
}
