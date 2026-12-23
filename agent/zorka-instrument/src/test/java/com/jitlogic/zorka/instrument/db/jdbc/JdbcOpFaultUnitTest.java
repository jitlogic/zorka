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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.test.modules.JdbcOpTestModule;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.FaultKit;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The processors of the logical operation under faults: unusable values, and a failing Span processor. */
public class JdbcOpFaultUnitTest extends JdbcDispatchBase {

    private static final List<Object> EXECS = Collections.synchronizedList(new ArrayList<Object>());

    /** Whether the Span processor of {@link FaultySpanModule} returns null; else its {@code newAttr} throws. */
    private static volatile boolean returnNull;

    private static volatile JdbcOpContext operations;

    /** JDBC with a failing context processor in the Span ENTER list, and one Probe that opens frames. */
    public static class FaultySpanModule extends AgentModule {

        public FaultySpanModule(ModuleContext ctx) {
            super(ctx);
            Tracer broken = (Tracer) Proxy.newProxyInstance(Tracer.class.getClassLoader(),
                new Class<?>[]{Tracer.class}, (proxy, method, args) -> {
                    throw new IllegalStateException("injected fault");
                });
            JdbcOpContext ops = new JdbcOpContext(returnNull ? ctx.tracer() : broken, true);
            operations = ops;
            SpyProcessor span = ops.span();
            SpyProcessor dropping = rec -> {
                span.process(rec);
                return null;
            };
            new JdbcProbes(ctx, ctx.group("jdbc"), new JdbcStatements(ctx.dyn(), 1000),
                Arrays.asList(returnNull ? dropping : span), Collections.<SpyProcessor>emptyList(), null);

            SpyProcessor record = rec -> {
                EXECS.add(rec.get(JdbcModule.OP_EXECS));
                return rec;
            };
            Spy spy = ctx.spy();
            spy.add(spy.instrument("OP_FAULTY")
                .onEnter(spy.fetchArg("A", 0), ops.begin("a", "A"))
                .onReturn(ops.end(), record)
                .onError(ops.end(), record)
                .include(spy.byMethod(PACKAGE + "OpScenarios", "outer")));
        }
    }

    private static final ModuleCatalog FAULTY_SPAN = ModuleCatalog.of(
        ModuleCatalog.entry("jdbc", FaultySpanModule.class.getName(), ctx -> new FaultySpanModule(ctx), "java.sql."),
        ModuleCatalog.entry("tracer", TracerModule.class.getName(), ctx -> new TracerModule(ctx)));

    @Before
    public void reset() {
        EXECS.clear();
        JdbcOpTestModule.fault = null;
    }

    @Test
    public void noProcessorThrowsOnAnUnusableValue() {
        ModuleCatalog catalog = JdbcOpTestModule.catalog();
        FaultKit.Report report = FaultKit.run(catalog, CatalogRuns.of(catalog, CatalogRuns.goldenRoot()));

        assertEquals(report.sites().toString(), Collections.emptyList(), report.failures());
        // the kit reached opEnd with tokens it put in itself
        assertTrue(report.ran().contains("OP_DAMAGED RETURN ENTER>RETURN>SUBMIT HostileObject"));
        assertTrue(report.ran().contains("OP_DAMAGED ERROR ENTER>ERROR>SUBMIT HostileObject"));
    }

    @Test
    public void aThrowingSpanProcessorChangesNoCallAndLosesNoCount() {
        assertCallsUnchanged(false);
    }

    @Test
    public void aSpanProcessorReturningNullChangesNoCall() {
        assertCallsUnchanged(true);
    }

    private void assertCallsUnchanged(boolean dropRecord) {
        returnNull = dropRecord;
        start(FAULTY_SPAN);
        Object source = source("pool", URL);

        assertEquals(Collections.<Object>singletonList(3), operation(source));
        assertEquals(0, operations.depth());

        SQLException failure = new SQLException("x", "1");
        scenario("fail", source, failure);
        try {
            operation(source);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e.getCause());
        }
        assertEquals(0, operations.depth());
        assertEquals(Arrays.<Object>asList(1, 1), EXECS);
    }

    /** @return what one execution inside a frame returned */
    private Object operation(Object source) {
        Callable<Object> body = () -> run(source, "executeUpdate()", "UPDATE t SET a = ?", 1);
        return app.call(PACKAGE + "OpScenarios", "outer", "x", "y", body);
    }
}
