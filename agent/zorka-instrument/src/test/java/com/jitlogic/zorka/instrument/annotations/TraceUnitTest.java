package com.jitlogic.zorka.instrument.annotations;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code @Trace}: the Span, its operation, type, limit and condition, and a Span of another Module on the method. */
public class TraceUnitTest extends AnnotationsTestBase {

    @Test
    public void beginsASpanOfTypeAppWithTheOperation() {
        start();
        assertEquals("NEW", call("Traces", "place", new Order("o1", "NEW")));
        TraceRecord span = onlySpan("app");
        assertEquals(map("app.operation", "place-order", "order.id", "o1", "order.status", "NEW"), attrs(span));
        assertEquals(Collections.singletonList("step"), methods(span));
        assertFalse(error(span));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void isAChildOfTheSurroundingSpanWhichGetsTheSpanValues() {
        start();
        traced("Traces", "place", new Order("o1", "NEW"));
        assertEquals(map("order.id", "o1"), attrs(onlySpan("outer")));
        assertEquals(map("app.operation", "place-order", "order.id", "o1", "order.status", "NEW"),
            attrs(onlySpan("app")));
    }

    @Test
    public void isAChildInTheTraceOfTheRequestWithDistributedTracing() {
        start("agent.attrs.local.service", "orders-full", "tracer.distributed", "yes");
        traced("Traces", "checkout", new Order("o1", "NEW"));
        assertEquals(0, onlySpan("outer").getMarker().getDstate().getParentId());
        SpanContexts.assertChild(onlySpan("outer"), onlySpan("app"));
        SpanContexts.assertChild(onlySpan("app"), onlySpan("job"));
        assertEquals(map("app.operation", "checkout", "local.service", "orders-full", "span.kind", "COMPONENT"),
            attrs(onlySpan("app")));
    }

    @Test
    public void hasNoContextWithoutDistributedTracing() {
        start("agent.attrs.local.service", "orders-full");
        traced("Traces", "checkout", new Order("o1", "NEW"));
        // Trace Type, thread and the other attributes of the agent are checked in attrs()
        assertEquals(map("app.operation", "checkout", "local.service", "orders-full"), attrs(onlySpan("app")));
        assertEquals(map("app.operation", "charge NEW by me", "local.service", "orders-full"), attrs(onlySpan("job")));
        assertEquals(Collections.emptyList(), problems());
        assertNull(onlySpan("app").getMarker().getDstate());
        assertNull(onlySpan("job").getMarker().getDstate());
        assertEquals("only the Call Tree has it below the request", Arrays.asList("checkout", "charge"),
            methods(onlySpan("outer")));
    }

    @Test
    public void isARootWithoutARequest() {
        start("tracer.distributed", "yes");
        call("Traces", "checkout", new Order("o1", "NEW"));
        assertEquals(0, onlySpan("app").getMarker().getDstate().getParentId());
        SpanContexts.assertChild(onlySpan("app"), onlySpan("job"));
    }

    @Test
    public void spanOfAnotherModuleKeepsItsAttributesAndContext() {
        start("agent.attrs.local.service", "orders-full", "tracer.distributed", "yes");
        beginJobAt("Traces", "job");
        traced("Traces", "job", 1);
        TraceRecord job = onlySpan("job");
        assertEquals(map("app.operation", "report", "day", 1, "month", 1, "rows", "2"), attrs(job));
        assertNull(job.getMarker().getDstate());
        assertEquals(0, spans("db").size());
    }

    @Test
    public void operationIsATextAndTheTypeCanBeGiven() {
        start();
        call("Traces", "charge", new Order("o1", "NEW"), "somebody");
        assertEquals(map("app.operation", "charge NEW by som"), attrs(onlySpan("job")));
        call("Traces", "charge", null, "me");
        assertEquals(map("app.operation", "charge none by me"), attrs(spans("job").get(1)));
    }

    @Test
    public void conditionDecidesAtEntryAndAttributesStay() {
        start();
        traced("Traces", "large", 100);
        assertEquals(map("app.operation", "large", "amount", 100, "sum", "101"), attrs(onlySpan("app")));

        traced("Traces", "large", 99);
        assertEquals(1, spans("app").size());
        TraceRecord outer = spans("outer").get(1);
        assertEquals(map("amount", 99), attrs(outer));
        assertEquals(map("amount", 99, "sum", "100"), attrs(method(outer, "large")));
    }

    @Test
    public void withoutASpanThereIsNothingToRecord() {
        start();
        assertEquals(100, call("Traces", "large", 99));
        assertEquals(0, spans("app").size());
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void minDurationIsTheLimitOfATrace() {
        start();
        call("Traces", "neverSlowEnough");
        assertEquals(0, spans("app").size());
        call("Traces", "sleeping", 20L);
        assertEquals(map("app.operation", "sleeping"), attrs(onlySpan("app")));
    }

    @Test
    public void withoutMinDurationTheConfiguredLimitApplies() {
        start("tracer.min.trace.time", "60000");
        call("Traces", "changing", new Order("o1", "NEW"));
        assertEquals(0, spans("app").size());
        call("Traces", "anyDuration");
        assertEquals(map("app.operation", "quick"), attrs(onlySpan("app")));
    }

    @Test
    public void exceptionMarksTheSpan() {
        start();
        try {
            call("Traces", "boom");
            fail("boom");
        } catch (IllegalStateException e) {
            assertEquals("boom", e.getMessage());
        }
        TraceRecord span = onlySpan("app");
        assertTrue(error(span));
        assertEquals(map("app.operation", "boom"), attrs(span));
    }

    @Test
    public void nestedCallsHaveTheirOwnSpans() {
        start();
        call("Traces", "nested", 2);
        java.util.Set<Object> operations = new java.util.TreeSet<Object>();
        for (TraceRecord r : spans("app")) {
            operations.add(attrs(r).get("app.operation"));
        }
        assertEquals(new java.util.TreeSet<Object>(Arrays.asList("level 0", "level 1", "level 2")), operations);
    }

    @Test
    public void privateAndDefaultMethods() {
        start();
        call("Traces", "instance");
        assertEquals(2, spans("app").size());
        assertEquals(map("app.operation", "hidden me"), attrs(spans("app").get(0)));
        assertEquals(map("app.operation", "default"), attrs(spans("app").get(1)));
    }

    @Test
    public void spanOfAnotherModuleOnTheMethodIsKeptAndGetsEverything() {
        start();
        beginJobAt("Traces", "job");
        for (int day = 1; day <= 3; day++) {
            traced("Traces", "job", day);
        }
        assertEquals(3, spans("job").size());
        assertEquals(0, spans("db").size());
        assertEquals(map("app.operation", "report", "day", 1, "month", 1, "rows", "2"), attrs(spans("job").get(0)));
        assertEquals(map(), attrs(spans("outer").get(0)));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void tracerOffLeavesTheClassAlone() {
        start(false);
        assertEquals(null, transform("Traces"));
        assertEquals("NEW", call("Traces", "place", new Order("o1", "NEW")));
    }
}
