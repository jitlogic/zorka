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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.ENTITY_ATTRS;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.FUNCTION;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;

/**
 * Probes of Spring's {@code DatabaseClient} (6.0 to 7.1) and {@code R2dbcEntityTemplate}. A {@code ResultFunction} is
 * made in the calling request and applied once the pool delivers a connection, on any thread, maybe inside another
 * request: it carries the context of the caller, and the entity of the template operation that made it.
 */
final class SpringR2dbcProbes {

    private static final String RESULT_FUNCTION = "org.springframework.r2dbc.core.ResultFunction";
    private static final String TEMPLATE = "org.springframework.data.r2dbc.core.R2dbcEntityTemplate";
    private static final String QUERY = "org.springframework.data.relational.core.query.Query";
    private static final String UPDATE = "org.springframework.data.relational.core.query.Update";

    private static final String THIS = "THIS";
    private static final String ENTITY = "ENTITY";

    private final Spy spy;
    private final Tracer tracer;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    SpringR2dbcProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        group.add(
            spy.instrument("R2DBC_CLIENT")
                .onReturn(spy.fetchArg(THIS, 0), tracer.handOff(THIS), step(rec -> spans.function(rec.get(THIS))))
                .include(spy.byMethod(0, RESULT_FUNCTION, "<init>", null)),

            // by its argument: the bridge apply(Object) calls it
            spy.instrument("R2DBC_CLIENT_APPLY")
                .onEnter(spy.fetchArg(THIS, 0), step(rec -> spans.enter(rec, FUNCTION, rec.get(THIS))))
                .onReturn(spans.leave(FUNCTION))
                .onError(spans.leave(FUNCTION))
                .include(spy.byMethod(0, RESULT_FUNCTION, "apply", null, "io.r2dbc.spi.Connection", Spy.SM_NOARGS)),

            template("R2DBC_TEMPLATE", 2, "~select|selectOne|count|exists|delete", QUERY, "Class", Spy.SM_NOARGS),
            template("R2DBC_TEMPLATE_UPDATE", 3, "update", QUERY, UPDATE, "Class", Spy.SM_NOARGS),
            template("R2DBC_TEMPLATE_ENTITY", 1, "~insert|update|delete", "Object", Spy.SM_NOARGS));
    }

    /** @param entityArg the argument with the entity or its class */
    private SpyDefinition template(String name, int entityArg, String methods, String... argTypes) {
        return spy.instrument(name)
            .onEnter(spy.fetchArg(ENTITY, entityArg), operation())
            .onReturn(spans.leave(ENTITY_ATTRS))
            .onError(spans.leave(ENTITY_ATTRS))
            .include(spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, methods, null, argTypes));
    }

    /** The outermost operation names the entity of the functions made in it. */
    private SpyProcessor operation() {
        return step(rec -> {
            Object entity = rec.get(ENTITY);
            if (entity != null && spans.frame().entity == null) {
                Class<?> type = entity instanceof Class ? (Class<?>) entity : entity.getClass();
                Map<String, Object> attrs = new HashMap<String, Object>();
                attrs.put(R2dbcSpans.ENTITY, type.getSimpleName());
                attrs.put(R2dbcSpans.API, "entity_template");
                spans.enter(rec, ENTITY_ATTRS, attrs);
            }
        });
    }
}
