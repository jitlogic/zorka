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
package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A consumer of the JDBC logical operation ({@link JdbcModule#opBegin}, {@link JdbcModule#opEnd}), as the Modules of
 * upper layers are: Probes of the methods of the fake {@code OpScenarios}. After {@code opEnd} each records what it
 * put into {@link JdbcModule#OP_EXECS} in {@link #EXECS}. Not in {@link TestModules#catalog()}: its catalog is
 * {@link #catalog()}.
 *
 * <p>{@link #fault} breaks the context's processors: {@code begin-*} replaces {@code opBegin} by a processor that
 * fails, {@code end-*} runs {@code opEnd} and fails then; {@code *-throw} throws, {@code *-null} returns null.</p>
 */
public class JdbcOpTestModule extends AgentModule {

    private static final String SCENARIOS = "com.jitlogic.zorka.instrument.db.jdbc.fake.OpScenarios";

    public static final List<Object> EXECS = Collections.synchronizedList(new ArrayList<Object>());

    public static volatile String fault;

    private final Spy spy;
    private final JdbcModule jdbc;

    public JdbcOpTestModule(ModuleContext ctx) {
        super(ctx);
        spy = ctx.spy();
        jdbc = ctx.require(JdbcModule.class);

        spy.add(
            layer("OP_OUTER", "outer")
                .onEnter(spy.fetchArg("A", 0), spy.fetchArg("B", 1), begin("a", "A", "b", "B")),
            layer("OP_INNER", "inner")
                .onEnter(spy.fetchArg("B", 0), spy.fetchArg("C", 1), begin("b", "B", "c", "C")),
            layer("OP_DEEP", "deep").onEnter(spy.fetchArg("D", 0), begin("d", "D")),
            spy.instrument("OP_UNCLOSED")
                .onEnter(spy.fetchArg("U", 0), begin("u", "U"))
                .include(spy.byMethod(SCENARIOS, "unclosed")),
            spy.instrument("OP_DAMAGED")
                .onEnter(spy.fetchArg("A", 0), begin("a", "A"))
                .onReturn(spy.fetchRetVal(JdbcModule.OP_TOKEN), end(), record())
                .onError(spy.fetchError(JdbcModule.OP_TOKEN), end(), record())
                .include(spy.byMethod(SCENARIOS, "damaged")));
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            ModuleCatalog.entry("test/jdbc-op", JdbcOpTestModule.class.getName(), ctx -> new JdbcOpTestModule(ctx)),
            ModuleCatalog.entry("jdbc", JdbcModule.class.getName(), ctx -> new JdbcModule(ctx), "java.sql."),
            ModuleCatalog.entry("tracer", TracerModule.class.getName(), ctx -> new TracerModule(ctx)));
    }

    /** A Probe of one layer method that closes its frame on return and on error. */
    private SpyDefinition layer(String name, String method) {
        return spy.instrument(name)
            .onReturn(end(), record())
            .onError(end(), record())
            .include(spy.byMethod(SCENARIOS, method));
    }

    private SpyProcessor record() {
        return rec -> {
            EXECS.add(rec.get(JdbcModule.OP_EXECS));
            return rec;
        };
    }

    private SpyProcessor begin(String... attrField) {
        SpyProcessor begin = jdbc.opBegin(attrField);
        return rec -> {
            if ("begin-throw".equals(fault)) {
                throw new IllegalStateException("injected fault");
            }
            return "begin-null".equals(fault) ? null : begin.process(rec);
        };
    }

    private SpyProcessor end() {
        SpyProcessor end = jdbc.opEnd();
        return rec -> {
            end.process(rec);
            if ("end-throw".equals(fault)) {
                throw new IllegalStateException("injected fault");
            }
            return "end-null".equals(fault) ? null : rec;
        };
    }
}
