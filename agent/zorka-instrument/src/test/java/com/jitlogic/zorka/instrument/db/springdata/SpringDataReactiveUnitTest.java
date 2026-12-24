package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class SpringDataReactiveUnitTest extends SpringDataTestBase {

    private static final String COUNT = "spring_data_repository_reactive_invocations_total";

    /** Methods of {@code ItemRepository} that return each reactive type, and a {@code suspend} function. */
    private static final String[] REACTIVE = {
        "findLater", "findAllLater", "findPublished", "findFlowable", "findFlow", "findSuspended"};

    private static final String[] SYNC = {"findByName", "findOne", "findById", "streamAll"};

    private double count(String repository, String method) {
        return value(COUNT, "spring_data_repository_name=\"" + repository + "\"",
            "spring_data_repository_method=\"" + method + "\"");
    }

    private long zabbix(String repository, String method) {
        Object ret = f.zabbix("spring.data.repository.reactive.count[" + repository + "," + method + "]");
        return ((Number) ret).longValue();
    }

    /** One call over either field set of the invoker; the one of 3 says the opposite of the truth in its own field. */
    private Object invoke(boolean version3, String method, boolean reactive, Callable<?> body) {
        return version3 ? app.call(APP, "call3", method, !reactive, body) : repository(method, null, body);
    }

    @Test
    public void everyInvocationOfAReactiveMethodIsCountedOnceAndHasNoSpan() {
        start();
        for (boolean version3 : new boolean[]{false, true}) {
            for (String method : REACTIVE) {
                Object result = new Object();
                double before = count("ItemRepository", method);
                assertSame(method, result, traced(() -> invoke(version3, method, true, () -> result)));
                assertEquals(method, before + 1, count("ItemRepository", method), 0);
                assertEquals(method, "outer", type(span()));
            }
        }
        for (String method : REACTIVE) {
            assertEquals(method, 2, zabbix("ItemRepository", method));
        }
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void aSyncCallIsNotCountedAndKeepsItsSpan() {
        start();
        for (boolean version3 : new boolean[]{false, true}) {
            for (String method : SYNC) {
                invoke(version3, method, false, () -> "r");
                assertEquals(method, method, attr(span(), METHOD));
            }
        }
        assertEquals(0, value(COUNT), 0);
        assertNoSpyErrors();
    }

    @Test
    public void nestedReactiveCallsCountEach() {
        start();
        repository("findLater", "PartTreeJpaQuery", () -> repository("findByItem", "PartTreeJpaQuery", () -> null));
        assertEquals(1, count("ItemRepository", "findLater"), 0);
        assertEquals("the return type of findByItem is not reactive", 0, count("OrderRepository", "findByItem"), 0);
        repository("findLater", null, () -> repository("findAllLater", null, () -> null));
        assertEquals(2, count("ItemRepository", "findLater"), 0);
        assertEquals(1, count("ItemRepository", "findAllLater"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aCallThatThrowsIsCounted() {
        start();
        IllegalStateException failure = new IllegalStateException("application");
        try {
            repository("findLater", null, () -> {
                throw failure;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertEquals(1, count("ItemRepository", "findLater"), 0);
        assertEquals(0, spans().size());
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void withoutTracingTheInvocationsAreStillCounted() {
        startWithoutTracing();
        assertNull(repository("findLater", null, () -> null));
        assertEquals(1, zabbix("ItemRepository", "findLater"));
        assertEquals(Collections.<TraceRecord>emptyList(), spans());
        assertNoSpyErrors();
    }

    @Test
    public void theSwitchOfTheGroupLeavesNoSeries() {
        start("spring.data.instrument", "no");
        assertEquals(Collections.emptyList(), probes());
        repository("findLater", null, () -> null);
        assertEquals(0, value(COUNT), 0);
    }
}
