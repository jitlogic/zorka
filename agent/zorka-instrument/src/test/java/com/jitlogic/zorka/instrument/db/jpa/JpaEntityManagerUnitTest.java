package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JpaEntityManagerUnitTest extends JpaTestBase {

    private static final String[] NAMESPACES = {"jakarta", "javax"};

    private static final String[] OPS = {
        "find", "getReference", "persist", "merge", "remove", "refresh", "lock", "flush"};

    /** @return {@code jpa.operation} of each Span emitted since the last call */
    private List<Object> operations() {
        synchronized (out) {
            List<Object> ret = new ArrayList<Object>();
            for (TraceRecord r : out) {
                ret.add(attr(r, "jpa.operation"));
            }
            out.clear();
            return ret;
        }
    }

    @Test
    public void everyOperationNamesTheStatementsItRuns() {
        start();
        Object source = source("pool", URL);
        for (String ns : NAMESPACES) {
            Object entities = call("entities", ns, source, null);
            for (String op : OPS) {
                call("run", ns, entities, op);
                // merge uses persist in the implementation: the outermost operation names both statements
                assertEquals(ns + " " + op, "merge".equals(op)
                    ? Arrays.<Object>asList(op, op) : Arrays.<Object>asList(op), operations());
                call("sql", source);
                assertEquals(ns + " after " + op, Arrays.asList((Object) null), operations());
            }
        }
        assertNoSpyErrors();
    }

    @Test
    public void anOperationThatThrowsLeavesNoStateBehind() {
        start();
        Object source = source("pool", URL);
        for (String ns : NAMESPACES) {
            IllegalStateException failure = new IllegalStateException("application");
            Object entities = call("entities", ns, source, failure);
            try {
                call("run", ns, entities, "find");
                fail("no exception");
            } catch (IllegalStateException e) {
                assertSame(failure, e);
            }
            assertEquals(ns, Arrays.<Object>asList("find"), operations());
            call("sql", source);
            assertEquals(ns, Arrays.asList((Object) null), operations());
        }
        assertNoSpyErrors();
    }

    @Test
    public void withoutTracingTheOperationProbesAreNotRegistered() {
        startWithoutTracing();
        for (String probe : probes()) {
            assertEquals(probe, false, probe.startsWith("JPA_EM_"));
        }
    }

    @Test
    public void theSwitchOfTheGroupRegistersNothing() {
        start("jpa.instrument", "no");
        assertEquals(Arrays.asList(), probes());

        call("lockException", "jakarta", "optimistic", 0, null);
        for (String line : collected()) {
            assertTrue(line, !line.contains("jpa_") && !line.contains("hibernate_"));
        }
    }
}
