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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.modules.JdbcOpTestModule;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** The logical operation around instrumented JDBC fakes: Probes of upper layers, real dispatch and real Spans. */
public class JdbcOpDispatchUnitTest extends JdbcDispatchBase {

    private static final String UPDATE = "UPDATE t SET a = ?";

    private Object source;

    @Before
    public void reset() {
        JdbcOpTestModule.EXECS.clear();
        JdbcOpTestModule.fault = null;
    }

    private void start(String... props) {
        String[] all = Arrays.copyOf(new String[]{"modules", "jdbc,test/jdbc-op"}, 2 + props.length);
        System.arraycopy(props, 0, all, 2, props.length);
        start(JdbcOpTestModule.catalog(), all);
        source = source("pool", URL);
    }

    // the layers of OpScenarios, each around a body

    private Object layer(String name, Object... args) {
        return app.call(PACKAGE + "OpScenarios", name, args);
    }

    private Callable<Object> outer(Object a, Object b, Callable<?> body) {
        return () -> layer("outer", a, b, body);
    }

    private Callable<Object> inner(Object b, Object c, Callable<?> body) {
        return () -> layer("inner", b, c, body);
    }

    private static Object call(Callable<?> body) {
        try {
            return body.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Callable<Object> all(Callable<?>... bodies) {
        return () -> {
            Object ret = null;
            for (Callable<?> body : bodies) {
                ret = body.call();
            }
            return ret;
        };
    }

    private Callable<Object> executions(int times) {
        return () -> run(source, "executeUpdate()", UPDATE, times);
    }

    private Callable<Object> commit() {
        return () -> run(source, "commit", null, 1);
    }

    private int depth() {
        return f.module(JdbcModule.class).opContext().depth();
    }

    /** @return the attributes {@code a}, {@code b}, {@code c}, {@code d} and {@code u} of each Span */
    private List<String> contexts() {
        List<String> ret = new ArrayList<String>();
        for (TraceRecord r : out) {
            StringBuilder sb = new StringBuilder();
            for (String name : new String[]{"a", "b", "c", "d", "u"}) {
                Object value = attr(r, name);
                if (value != null) {
                    sb.append(sb.length() > 0 ? " " : "").append(name).append('=').append(value);
                }
            }
            ret.add(sb.toString());
        }
        return ret;
    }

    @Test
    public void nestedFramesPutTheirAttributesOnEveryJdbcSpan() {
        start();
        call(outer(1, "outer", inner("inner", 3, all(executions(3), commit()))));

        String both = "a=1 b=inner c=3";
        assertEquals(describe(), Arrays.asList(both, both, both, both), contexts());
        assertEquals("inner, then outer", Arrays.<Object>asList(3, 3), JdbcOpTestModule.EXECS);
        assertEquals(0, depth());
        assertNoSpyErrors();
    }

    @Test
    public void afterTheInnerFrameClosedTheOuterOneRemains() {
        start();
        call(outer(1, "outer", all(inner("inner", 3, all(executions(3), commit())), executions(1))));

        assertEquals(describe(), 5, out.size());
        assertEquals("a=1 b=outer", contexts().get(4));
        assertEquals(Arrays.<Object>asList(3, 4), JdbcOpTestModule.EXECS);
    }

    @Test
    public void aNullValueLeavesItsAttributeUnsetAndASpanOutsideAFrameHasNone() {
        start();
        call(all(executions(1), outer(null, "x", executions(1)), executions(1)));

        assertEquals(describe(), Arrays.asList("", "b=x", ""), contexts());
        assertEquals(0, depth());
    }

    @Test
    public void aThrowingOperationLeavesNoStateBehind() {
        start();
        RuntimeException failure = new IllegalStateException("application");
        try {
            call(outer(1, "outer", inner("inner", 3, all(executions(1), () -> {
                throw failure;
            }))));
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(failure, e);
        }
        assertEquals(0, depth());
        assertEquals(Arrays.<Object>asList(1, 1), JdbcOpTestModule.EXECS);
        call(executions(1));
        assertEquals(describe(), Arrays.asList("a=1 b=inner c=3", ""), contexts());
    }

    @Test
    public void theOuterFrameClosesWhatAnInnerProbeLeftOpen() {
        start();
        call(all(outer(1, "outer", all(() -> layer("unclosed", "left", executions(1)), executions(1))),
            executions(1)));

        assertEquals(describe(), Arrays.asList("a=1 b=outer u=left", "a=1 b=outer u=left", ""), contexts());
        assertEquals(Arrays.<Object>asList(2), JdbcOpTestModule.EXECS);
        assertEquals(0, depth());
    }

    @Test
    public void twentyNestedFramesStoreSixteenAndAllClose() {
        start();
        Callable<Object> body = all(executions(1), () -> depth());
        Callable<Object> deepest = body;
        for (int i = 20; i >= 1; i--) {
            Callable<Object> below = deepest;
            Object level = i;
            deepest = () -> layer("deep", level, below);
        }
        assertEquals(20, call(deepest));

        assertEquals(describe(), Arrays.asList("d=16"), contexts());
        List<Object> execs = new ArrayList<Object>();
        for (int i = 20; i >= 1; i--) {
            execs.add(i > 16 ? null : 1);
        }
        assertEquals(execs, JdbcOpTestModule.EXECS);
        assertEquals(0, depth());
        assertNoSpyErrors();
    }

    @Test
    public void withTheGroupOffTheOperationDoesNothing() {
        start("jdbc.instrument", "no");
        assertEquals(0, call(outer(1, "outer", all(executions(1), () -> depth()))));

        assertEquals(Arrays.<Object>asList((Object) null), JdbcOpTestModule.EXECS);
        assertEquals(describe(), 0, out.size());
        assertNoSpyErrors();
    }

    @Test
    public void withTracingOffTheOperationDoesNothing() {
        start("tracer", "no");
        assertEquals(0, call(outer(1, "outer", all(executions(1), () -> depth()))));

        assertEquals(Arrays.<Object>asList((Object) null), JdbcOpTestModule.EXECS);
        assertNoSpyErrors();
    }

    @Test
    public void aHostileValueChangesNoCall() {
        start();
        Object hostile = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("hostile");
            }
        };
        assertSame(source, call(outer(hostile, "x", all(executions(1), () -> source))));

        assertEquals(describe(), Arrays.asList("b=x"), contexts());
        assertEquals(0, depth());
        assertNoSpyErrors();
    }

    @Test
    public void aDamagedTokenChangesNoCallAndLeavesNoState() {
        start();
        for (Object token : new Object[]{"0", -1, 7, new Object()}) {
            assertSame(token, layer("damaged", token));
            assertEquals(String.valueOf(token), 0, depth());
        }
        RuntimeException failure = new IllegalStateException("application");
        try {
            layer("damaged", failure);
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(failure, e);
        }
        assertEquals(0, depth());
        assertNull(JdbcOpTestModule.EXECS.get(0));
        assertNoSpyErrors();
    }

    @Test
    public void failingContextProcessorsChangeNoCall() {
        start();
        RuntimeException failure = new IllegalStateException("application");
        for (String fault : new String[]{"begin-throw", "begin-null", "end-throw", "end-null"}) {
            JdbcOpTestModule.fault = fault;
            out.clear();
            Object result = new Object();
            assertSame(fault, result, call(outer(1, "x", inner("y", 3, all(executions(1), () -> result)))));
            assertEquals(fault, 0, depth());
            // the fault took effect: without opBegin there is no frame, opEnd fails only after it closed one
            assertEquals(fault, fault.startsWith("begin") ? "" : "a=1 b=y c=3", contexts().get(0));
            try {
                call(outer(1, "x", all(executions(1), () -> {
                    throw failure;
                })));
                fail(fault + ": no exception");
            } catch (RuntimeException e) {
                assertSame(fault, failure, e);
            }
            assertEquals(fault, 0, depth());
        }
    }
}
