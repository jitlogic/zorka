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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HandlerNames;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.rest.RestModule;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.Arrays;
import java.util.List;

/**
 * Jersey 3.1 and 4.0 server attributes (Module {@code libs/jersey}), Probe {@code JERSEY_RESOURCE} in the Probe
 * Group {@code jaxrs} ({@link RestModule#group()}). On entry of {@code ResourceMethodInvoker.apply(
 * RequestProcessingContext)}, once per request that matched a resource method, it sets {@code code.function.name}
 * (resource class and method) and {@code http.route} (Jersey base path and the matched templates) on the
 * {@code http} server Span of the servlet container. It begins no Span and records no metric: the request is counted
 * by {@code http.server.request.duration} under its route. Nothing is read without an open server request, and
 * anything unexpected leaves the attribute unset.
 */
public class JerseyModule extends AgentModule {

    private static final String THIS = "THIS";
    private static final String PCTX = "PCTX";

    public JerseyModule(ModuleContext ctx) {
        super(ctx);
        RestModule rest = ctx.require(RestModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        Spy spy = ctx.spy();

        // Typed matcher: ResourceMethodInvoker also has the synthetic bridge apply(Object), which would run the
        // Probe twice per request.
        rest.group().add(spy.instrument("JERSEY_RESOURCE")
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(PCTX, 1), resource(http, ctx.dyn()))
            .include(spy.byMethod(0, "org.glassfish.jersey.server.model.ResourceMethodInvoker", "apply",
                "org.glassfish.jersey.server.ContainerResponse",
                "org.glassfish.jersey.server.internal.process.RequestProcessingContext")));

        ZabbixModule.tagMetadata(ctx, "JERSEY");
    }

    /**
     * Sets {@code code.function.name} and {@code http.route} of the server request of the calling thread from the
     * invoker ({@code THIS}) and the {@code RequestProcessingContext} ({@code PCTX}); each only when its values were
     * read in full. It always returns the record and never throws.
     */
    static SpyProcessor resource(final HttpModule http, final Dyn dyn) {
        return rec -> {
            try {
                if (http.serverActive()) {
                    function(http, dyn, rec.get(THIS));
                    route(http, dyn, rec.get(PCTX));
                }
            } catch (RuntimeException | LinkageError e) {
                // an attribute left unset; the application is not affected
            }
            return rec;
        };
    }

    private static void function(HttpModule http, Dyn dyn, Object invoker) {
        Object cls = dyn.call(invoker, "getResourceClass");
        Object method = dyn.call(invoker, "getResourceMethod");
        if (cls instanceof Class && method instanceof Method) {
            http.setServerAttr("code.function.name", HandlerNames.of((Class<?>) cls, (Method) method));
        }
    }

    private static void route(HttpModule http, Dyn dyn, Object pctx) {
        Object req = dyn.call(pctx, "request");
        Object base = dyn.call(req, "getBaseUri");
        Object info = dyn.call(req, "getUriInfo");
        Object ts = dyn.call(info, "getMatchedTemplates");
        if (!(base instanceof URI) || !(ts instanceof List)) {
            return;
        }
        List<?> templates = (List<?>) ts;
        String[] texts = new String[templates.size()];
        for (int i = 0; i < texts.length; i++) {
            Object t = dyn.call(templates.get(i), "getTemplate");
            if (!(t instanceof String)) {
                return;
            }
            texts[i] = (String) t;
        }
        http.setServerRoute(route(((URI) base).getPath(), Arrays.asList(texts)));
    }

    /**
     * @param basePath  path of the base URI: servlet context path and Jersey mapping, e.g. {@code /jersey/}; may be null
     * @param templates the matched templates as Jersey lists them, most specific first
     * @return the route: the base path and the templates, least specific first, each part without its surrounding
     *         slashes, joined by one {@code /}, with a leading {@code /} and no trailing one ({@code /} for none)
     */
    static String route(String basePath, List<String> templates) {
        StringBuilder sb = new StringBuilder();
        append(sb, basePath);
        for (int i = templates.size() - 1; i >= 0; i--) {
            append(sb, templates.get(i));
        }
        return sb.length() == 0 ? "/" : sb.toString();
    }

    private static void append(StringBuilder sb, String part) {
        if (part == null) {
            return;
        }
        int from = 0;
        int to = part.length();
        while (from < to && part.charAt(from) == '/') {
            from++;
        }
        while (to > from && part.charAt(to - 1) == '/') {
            to--;
        }
        if (to > from) {
            sb.append('/').append(part, from, to);
        }
    }
}
