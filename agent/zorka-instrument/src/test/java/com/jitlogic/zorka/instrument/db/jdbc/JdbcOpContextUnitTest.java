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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The processors of the logical-operation context, on plain records. */
public class JdbcOpContextUnitTest {

    /** Attributes the Span processor set since {@link #span}; a later write of a name wins, as in the tracers. */
    private final Map<String, Object> attrs = new LinkedHashMap<String, Object>();

    private final Tracer tracer = (Tracer) Proxy.newProxyInstance(Tracer.class.getClassLoader(),
        new Class<?>[]{Tracer.class}, new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                if (!"newAttr".equals(method.getName())) {
                    throw new UnsupportedOperationException(method.getName());
                }
                attrs.put((String) args[0], args[1]);
                return null;
            }
        });

    private final JdbcOpContext ops = new JdbcOpContext(tracer, true);

    private static Map<String, Object> record(Object... fieldValue) {
        Map<String, Object> ret = new HashMap<String, Object>();
        for (int i = 0; i < fieldValue.length; i += 2) {
            ret.put((String) fieldValue[i], fieldValue[i + 1]);
        }
        return ret;
    }

    private static Map<String, Object> run(SpyProcessor p, Map<String, Object> rec) {
        assertSame(rec, p.process(rec));
        return rec;
    }

    /** @return the attributes a Span of an execution gets */
    private Map<String, Object> span() {
        return span(record());
    }

    private Map<String, Object> span(Map<String, Object> rec) {
        attrs.clear();
        run(ops.span(), rec);
        return new LinkedHashMap<String, Object>(attrs);
    }

    private static Map<String, Object> map(Object... nameValue) {
        return record(nameValue);
    }

    @Test
    public void spansCopyTheAttributesOfTheOpenFramesAndTheInnerFrameWins() {
        Map<String, Object> outer = run(ops.begin("a", "A", "b", "B"), record("A", 1, "B", "outer"));
        Map<String, Object> inner = run(ops.begin("b", "B", "c", "C"), record("B", "inner", "C", 3));
        assertEquals(map("a", "1", "b", "inner", "c", "3"), span());
        run(ops.end(), inner);
        assertEquals(map("a", "1", "b", "outer"), span());
        run(ops.end(), outer);
        assertEquals(map(), span());
        assertEquals(0, ops.depth());
    }

    @Test
    public void eachFrameCountsTheExecutionsRunWhileItWasOpenButNoCommitOrRollback() {
        span(); // before any frame: counted nowhere
        Map<String, Object> outer = run(ops.begin("a", "A"), record("A", "x"));
        span();
        Map<String, Object> inner = run(ops.begin("b", "B"), record("B", "y"));
        span();
        span();
        assertEquals("a commit copies the attributes", map("a", "x", "b", "y"), span(record("JDBC_TX", Boolean.TRUE)));
        assertEquals(2, run(ops.end(), inner).get("JDBC_EXECS"));
        span();
        assertEquals(4, run(ops.end(), outer).get("JDBC_EXECS"));
    }

    @Test
    public void aFrameWithoutExecutionsCountsZero() {
        assertEquals(0, run(ops.end(), run(ops.begin(), record())).get("JDBC_EXECS"));
        assertEquals(0, ops.depth());
    }

    @Test
    public void closingAFrameClosesTheFramesLeftOpenAboveIt() {
        Map<String, Object> outer = run(ops.begin("a", "A"), record("A", "x"));
        run(ops.begin("b", "B"), record("B", "y")); // never closed
        span();
        assertEquals(1, run(ops.end(), outer).get("JDBC_EXECS"));
        assertEquals(0, ops.depth());
        assertEquals(map(), span());
    }

    @Test
    public void aRecordWithoutATokenClosesNothing() {
        run(ops.begin("a", "A"), record("A", "x"));
        assertFalse(run(ops.end(), record()).containsKey("JDBC_EXECS"));
        assertEquals(1, ops.depth());
    }

    @Test
    public void aDamagedTokenDropsTheThreadsWholeState() {
        for (Object token : new Object[]{"0", 0L, -1, 2, Integer.MAX_VALUE, new FaultValues.HostileObject()}) {
            run(ops.begin("a", "A"), record("A", "x"));
            run(ops.begin("b", "B"), record("B", "y"));
            assertFalse(run(ops.end(), record("JDBC_OP", token)).containsKey("JDBC_EXECS"));
            assertEquals(0, ops.depth());
            assertEquals(map(), span());
        }
    }

    @Test
    public void aTokenOnAThreadWithoutStateDoesNothing() {
        assertFalse(run(ops.end(), record("JDBC_OP", 0)).containsKey("JDBC_EXECS"));
        assertFalse(run(ops.end(), record("JDBC_OP", "x")).containsKey("JDBC_EXECS"));
        assertEquals(0, ops.depth());
    }

    @Test
    public void malformedArgumentsAreRefusedWhenTheProbeIsBuiltAlsoWhenInactive() {
        String[][] malformed = {{"a"}, {"a", "A", "b"}, {null, "A"}, {"a", null}, {"a", "A", "b", null}};
        for (JdbcOpContext context : new JdbcOpContext[]{ops, new JdbcOpContext(tracer, false)}) {
            for (String[] args : malformed) {
                try {
                    context.begin(args);
                    fail("accepted " + Arrays.toString(args));
                } catch (IllegalArgumentException e) {
                    assertTrue(e.getMessage(), e.getMessage().contains("opBegin"));
                }
            }
        }
    }

    @Test
    public void anAbsentOrUnreadableValueLeavesItsAttributeUnset() {
        Object nullText = new Object() {
            @Override
            public String toString() {
                return null;
            }
        };
        Map<String, Object> rec = run(ops.begin("n", "NULL", "m", "MISSING", "h", "HOSTILE", "t", "TEXT", "ok", "OK"),
            record("NULL", null, "HOSTILE", new FaultValues.HostileObject(), "TEXT", nullText, "OK", "y"));
        assertEquals(map("ok", "y"), span());
        assertEquals(1, run(ops.end(), rec).get("JDBC_EXECS"));
        assertEquals(0, ops.depth());
    }

    @Test
    public void framesBeyondTheSixteenthStoreNothingButStayPaired() {
        List<Map<String, Object>> frames = new ArrayList<Map<String, Object>>();
        for (int i = 1; i <= 20; i++) {
            frames.add(run(ops.begin("a" + i, "V", "last", "V"), record("V", i)));
        }
        assertEquals(20, ops.depth());
        Map<String, Object> got = span();
        assertEquals("16 own attributes and the shared one", 17, got.size());
        assertEquals("16", got.get("a16"));
        assertEquals("16", got.get("last"));
        for (int i = 20; i >= 1; i--) {
            Object execs = run(ops.end(), frames.get(i - 1)).get("JDBC_EXECS");
            assertEquals("frame " + i, i > 16 ? null : 1, execs);
            assertEquals(i - 1, ops.depth());
        }
    }

    @Test
    public void inactiveProcessorsPassRecordsThroughAndKeepNoState() {
        JdbcOpContext off = new JdbcOpContext(tracer, false);
        Map<String, Object> rec = record("A", "x");
        run(off.begin("a", "A"), rec);
        assertEquals(record("A", "x"), rec);
        assertEquals(0, off.depth());
        run(off.end(), rec);
        assertEquals(record("A", "x"), rec);
        run(off.span(), rec);
        assertEquals(record("A", "x"), rec);
    }
}
