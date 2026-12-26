/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.test.bridge;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.bridge.ServiceFailures;
import com.jitlogic.zorka.core.bridge.SpanConsumer;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static org.junit.Assert.*;

/** Calls of the service {@code spans}: their rows and results, the quiet thread around them, and their failures. */
public class SpanConsumerUnitTest extends ZorkaFixture {

    private final List<Object> calls = new ArrayList<Object>();
    private long errors;

    public SpanConsumerUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void countErrors() {
        errors = AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS);
    }

    @After
    public void clearTheSlot() {
        SpanConsumer.setActive(null);
    }

    private long errors() {
        return AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS) - errors;
    }

    private static SpanConsumer withoutOperations(boolean idsOnly) {
        return new SpanConsumer(idsOnly, null, null, null, null, null, null, null, new ServiceFailures("spans"));
    }

    @Test
    public void theArgumentsStandAtTheirPlacesAndTheResultsComeBack() {
        Object[] begun = {"link", "trace", "parent", "span", "newer"};
        SpanConsumer consumer = new SpanConsumer(false,
                row -> {
                    calls.addAll(Arrays.asList(row));
                    return begun;
                },
                (link, captured) -> "scope of " + link + ", " + captured,
                calls::add,
                () -> "captured",
                (link, setter) -> setter.accept("traceparent", "of " + link),
                row -> calls.addAll(Arrays.asList(row)),
                calls::add,
                new ServiceFailures("spans"));
        Function<String, String> getter = name -> null;
        Map<String, Object> attributes = Collections.singletonMap("http.route", "/");
        Throwable error = new IllegalStateException();

        assertSame(begun, consumer.begin(null, "outer", "handed off", "server", 17L, getter));
        assertEquals(Arrays.asList("outer", "handed off", "server", 17L, getter), calls);
        assertEquals("scope of link, handed off", consumer.enter(null, "link", "handed off"));
        assertEquals("captured", consumer.capture(null));

        calls.clear();
        consumer.leave(null, "scope");
        consumer.drop(null, "link");
        consumer.inject(null, "link", (name, value) -> calls.add(name + ": " + value));
        assertEquals(Arrays.asList("scope", "link", "traceparent: of link"), calls);

        calls.clear();
        consumer.end(null, "link", 18L, "HTTP", attributes, "500", error, true);
        assertEquals(Arrays.asList("link", 18L, "HTTP", attributes, "500", error, true), calls);
        assertEquals(0, errors());
    }

    @Test
    public void aMissingOperationGivesNothingAndIsNoFailure() {
        SpanConsumer consumer = withoutOperations(false);
        BiConsumer<String, String> setter = (name, value) -> fail(name);

        assertNull(consumer.begin(null, null, null, null, 0L, null));
        assertNull(consumer.enter(null, null, null));
        assertNull(consumer.capture(null));
        consumer.leave(null, "scope");
        consumer.inject(null, "link", setter);
        consumer.end(null, "link", 0L, "HTTP", Collections.<String, Object>emptyMap(), null, null, false);
        consumer.drop(null, "link");

        assertEquals(0, errors());
    }

    @Test
    public void theSlotHoldsTheActiveConsumer() {
        assertNull(SpanConsumer.active());
        SpanConsumer consumer = withoutOperations(true);

        SpanConsumer.setActive(consumer);

        assertSame(consumer, SpanConsumer.active());
        assertTrue(consumer.idsOnly());
        assertFalse(withoutOperations(false).idsOnly());
    }

    /*
     * The quiet thread and failures: the same for all operations, so each test drives all seven from one table.
     */

    /** How the tracer calls one operation. */
    private interface Call {
        Object with(SpanConsumer consumer, TraceHandler handler);
    }

    private static Map<String, Call> everyOperation() {
        Map<String, Call> operations = new LinkedHashMap<String, Call>();
        operations.put("begin", (c, h) -> c.begin(h, null, null, "server", 1L, null));
        operations.put("enter", (c, h) -> c.enter(h, "link", null));
        operations.put("leave", (c, h) -> {
            c.leave(h, "scope");
            return null;
        });
        operations.put("capture", (c, h) -> c.capture(h));
        operations.put("inject", (c, h) -> {
            c.inject(h, "link", (name, value) -> { });
            return null;
        });
        operations.put("end", (c, h) -> {
            c.end(h, "link", 2L, "HTTP", null, null, null, true);
            return null;
        });
        operations.put("drop", (c, h) -> {
            c.drop(h, "link");
            return null;
        });
        return operations;
    }

    /** A consumer whose operations all run the same code of the application. */
    private static SpanConsumer running(Runnable code) {
        return new SpanConsumer(false,
                row -> {
                    code.run();
                    return new Object[] {"link", "trace", null, "span"};
                },
                (link, captured) -> {
                    code.run();
                    return "scope";
                },
                scope -> code.run(),
                () -> {
                    code.run();
                    return "captured";
                },
                (link, setter) -> code.run(),
                row -> code.run(),
                link -> code.run(),
                new ServiceFailures("spans"));
    }

    private static boolean disabled(TraceHandler handler) {
        boolean disabled = handler.setDisabled(true);
        handler.setDisabled(disabled);
        return disabled;
    }

    private static boolean inSubmit() {
        boolean active = MainSubmitter.setInSubmit(true);
        MainSubmitter.setInSubmit(active);
        return active;
    }

    /** What instrumented code of the application does on its thread. */
    private static void instrumentedCode() {
        MainSubmitter.submit(SpyLib.ON_ENTER, 1, SpyLib.SF_IMMEDIATE, new Object[0]);
        MainSubmitter.traceEnter(77);
        MainSubmitter.traceError(new IllegalStateException("application"));
        MainSubmitter.traceEnter(78);
        MainSubmitter.traceReturn();
    }

    private LTraceHandler handler() {
        return ((LTracer) agentInstance.getTracer()).getLtHandler();
    }

    private static String describe(TraceRecord record) {
        StringBuilder text = new StringBuilder("(").append(record.getMid()).append(" calls=").append(record.getCalls())
                .append(" errors=").append(record.getErrors()).append(" ").append(record.getAttrs());
        for (int i = 0; i < record.numChildren(); i++) {
            text.append(describe(record.getChild(i)));
        }
        return text.append(")").toString();
    }

    /** Runs the code inside two methods of a Span. @return the Call Tree that the tracer submitted */
    private String callTree(Runnable code) {
        List<String> trees = new ArrayList<String>();
        ZorkaSubmitter<SymbolicRecord> output = record -> trees.add(describe((TraceRecord) record));
        agentInstance.getTracer().addOutput(output);
        LTraceHandler handler = handler();
        handler.traceEnter(42, 0L);
        tracer.traceBegin("HTTP", 0);
        handler.traceEnter(43, 1000000L);
        code.run();
        tracer.newAttr("after", "the call");
        handler.traceReturn(5000000L);
        handler.traceReturn(9000000L);
        agentInstance.getTracer().removeOutput(output);
        assertEquals(1, trees.size());
        return trees.get(0);
    }

    @Test
    public void nothingOfTheApplicationIsRecordedDuringACall() {
        List<Integer> submitted = new ArrayList<Integer>();
        MainSubmitter.setSubmitter((stage, id, flags, vals) -> submitted.add(id));
        String without = callTree(() -> { });
        assertNotEquals("the code of this test is recorded outside a call", without,
                callTree(SpanConsumerUnitTest::instrumentedCode));
        assertEquals(1, submitted.size());
        int[] ran = {0};
        SpanConsumer consumer = running(() -> {
            ran[0]++;
            instrumentedCode();
        });

        for (Map.Entry<String, Call> operation : everyOperation().entrySet()) {
            for (TraceHandler handler : new TraceHandler[] {handler(), null}) {
                assertEquals(operation.getKey(), without, callTree(() -> operation.getValue().with(consumer, handler)));
            }
        }

        assertEquals(14, ran[0]);
        assertEquals(1, submitted.size());
        assertEquals(0, errors());
    }

    @Test(timeout = 60000)
    public void anotherThreadIsNotAffected() throws Exception {
        List<Integer> submitted = Collections.synchronizedList(new ArrayList<Integer>());
        MainSubmitter.setSubmitter((stage, id, flags, vals) -> submitted.add(id));
        String without = callTree(() -> { });

        for (Map.Entry<String, Call> operation : everyOperation().entrySet()) {
            submitted.clear();
            CountDownLatch inside = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            SpanConsumer consumer = running(() -> {
                inside.countDown();
                await(release);
            });
            Thread caller = new Thread(() -> operation.getValue().with(consumer, null));
            caller.start();
            await(inside);

            assertNotEquals(operation.getKey(), without, callTree(SpanConsumerUnitTest::instrumentedCode));
            assertEquals(operation.getKey(), 1, submitted.size());
            assertTrue(operation.getKey(), caller.isAlive());

            release.countDown();
            caller.join();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private enum Caller { PASSES_ITS_HANDLER, PASSES_NULL, HAS_NO_TRACER }

    private enum Outcome { RETURNS, THROWS, TRACER_EXCHANGED }

    @Test
    public void bothFlagsAreAsBeforeAfterACall() {
        LTraceHandler own = handler();
        for (Map.Entry<String, Call> operation : everyOperation().entrySet()) {
            for (Caller caller : Caller.values()) {
                for (Outcome outcome : Outcome.values()) {
                    for (int before = 0; before < 4; before++) {
                        String which = operation.getKey() + ", " + caller + ", " + outcome + ", " + before;
                        flagsAroundACall(which, operation.getValue(), own, caller, outcome,
                                (before & 1) != 0, (before & 2) != 0);
                    }
                }
            }
        }
    }

    private void flagsAroundACall(String which, Call operation, LTraceHandler own, Caller caller, Outcome outcome,
                                  boolean inSubmitBefore, boolean disabledBefore) {
        LTracer exchanged = new LTracer(null, null, null);
        boolean[] ran = {false};
        SpanConsumer consumer = running(() -> {
            ran[0] = true;
            assertTrue(which, inSubmit());
            assertEquals(which, caller != Caller.HAS_NO_TRACER || disabledBefore, disabled(own));
            if (outcome == Outcome.TRACER_EXCHANGED) {
                MainSubmitter.setTracer(exchanged);
            } else if (outcome == Outcome.THROWS) {
                throw new AppError();
            }
        });
        MainSubmitter.setTracer(caller == Caller.HAS_NO_TRACER ? null : agentInstance.getTracer());
        MainSubmitter.setInSubmit(inSubmitBefore);
        own.setDisabled(disabledBefore);
        long errorsBefore = errors();
        try {
            operation.with(consumer, caller == Caller.PASSES_ITS_HANDLER ? own : null);

            assertTrue(which, ran[0]);
            assertEquals(which, inSubmitBefore, inSubmit());
            assertEquals(which, disabledBefore, disabled(own));
            assertFalse(which, disabled(exchanged.getHandler()));
            // the assertions inside the operation are caught and counted like any failure
            assertEquals(which, outcome == Outcome.THROWS ? 1 : 0, errors() - errorsBefore);
        } finally {
            MainSubmitter.setInSubmit(false);
            own.setDisabled(false);
            MainSubmitter.setTracer(agentInstance.getTracer());
        }
    }

    @Test
    public void aHandlerThatCannotBeMadeIsAFailureOfTheCall() {
        MainSubmitter.setTracer(new LTracer(null, null, null) {
            @Override
            public LTraceHandler getHandler() {
                throw new AppError();
            }
        });

        assertNull(running(() -> fail("called")).capture(null));

        assertEquals(1, errors());
        assertFalse(inSubmit());
    }

    /** Stands for an exception of the application, whose code runs when it is logged. */
    private static class AppError extends Error {
        AppError() {
            super("application");
        }
    }

    @Test
    public void anErrorOfAnOperationIsNothingForTheCaller() {
        try (MetricLogCapture log = new MetricLogCapture()) {
            SpanConsumer consumer = running(() -> {
                throw new AppError();
            });
            SpanConsumer.setActive(consumer);

            for (int i = 0; i < 2; i++) {
                for (Map.Entry<String, Call> operation : everyOperation().entrySet()) {
                    assertNull(operation.getKey(), operation.getValue().with(consumer, null));
                }
            }

            assertEquals(14, errors());
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "The service spans failed: ").size());
            assertSame("it stays registered", consumer, SpanConsumer.active());
        }
    }

    @Test
    public void aFailureIsReportedWhileTheThreadIsStillQuiet() {
        List<Integer> submitted = new ArrayList<Integer>();
        MainSubmitter.setSubmitter((stage, id, flags, vals) -> submitted.add(id));
        int[] read = {0};
        SpanConsumer consumer = running(() -> {
            throw new AppError() {
                @Override
                public String getMessage() {
                    read[0]++;
                    instrumentedCode();
                    return "application";
                }
            };
        });
        String without = callTree(() -> { });

        assertEquals(without, callTree(() -> consumer.capture(null)));

        assertTrue("the message was not read", read[0] > 0);
        assertEquals(Collections.emptyList(), submitted);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SpanConsumer beginning(Object result) {
        Function begin = row -> result;
        return new SpanConsumer(false, begin, null, null, null, null, null, null, new ServiceFailures("spans"));
    }

    @Test
    public void aResultOfBeginThatIsNoRowOfThisKindIsAFailure() {
        Object[] wrong = {
                "no row",
                new Object[] {"link", "trace", "parent"},
                new Object[] {"link", 1L, "parent", "span"},
                new Object[] {"link", "trace", 2L, "span"},
                new Object[] {"link", "trace", "parent", 3L},
        };
        for (int i = 0; i < wrong.length; i++) {
            assertNull("result " + i, beginning(wrong[i]).begin(null, null, null, null, 0L, null));
            assertEquals("result " + i, i + 1, errors());
        }
    }

    @Test
    public void noSpanWantedAndARowOfIdsOnlyAreNoFailures() {
        Object[] idsOnly = {null, "trace", null, null};

        assertNull(beginning(null).begin(null, null, null, null, 0L, null));
        assertSame(idsOnly, beginning(idsOnly).begin(null, null, null, null, 0L, null));

        assertEquals(0, errors());
    }
}
