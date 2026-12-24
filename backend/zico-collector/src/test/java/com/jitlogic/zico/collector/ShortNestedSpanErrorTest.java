package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import org.junit.jupiter.api.Test;

/**
 * A nested Span too short to be sent on its own travels inside its parent's chunk. It and its Method Calls are in error
 * exactly when they would be had it been sent on its own. From chunks the agent's Local Tracer produced.
 */
class ShortNestedSpanErrorTest extends LocalTracerSupport {

    /** Minimum trace time no nested Span of these tests reaches. */
    private static final long TOO_LONG = 500 * MS;

    private final Exception error = new IllegalStateException("out of stock");

    @Test
    void spanWithoutAnExceptionIsNotFailedAndNeitherIsAnyOfItsCalls() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, TOO_LONG);
        enter("lookup", 12 * MS);
        tracer.traceReturn(18 * MS);
        tracer.traceReturn(20 * MS);
        tracer.traceReturn(30 * MS);

        Span nested = span("reserve");
        assertThat(nested.error()).isFalse();
        MethodCall alone = CallTrees.of(nested);
        assertThat(alone.error()).isFalse();
        assertThat(alone.children()).singleElement().satisfies(call -> assertThat(call.error()).isFalse());

        Span outer = span("placeOrder");
        assertThat(outer.error()).isFalse();
        MethodCall inTree = CallTrees.of(outer).children().get(0);
        assertThat(inTree.error()).isFalse();
        assertThat(inTree.children()).singleElement().satisfies(call -> assertThat(call.error()).isFalse());
    }

    @Test
    void spanHoldingAnExceptionTheOuterSpanCatchesIsFailed() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, TOO_LONG);
        tracer.traceError(error, 20 * MS);
        tracer.traceReturn(30 * MS);

        Span nested = span("reserve");
        assertThat(nested.error()).isTrue();
        assertThat(CallTrees.of(nested).error()).isTrue();

        assertThat(span("placeOrder").error()).isFalse();
        MethodCall outer = CallTrees.of(span("placeOrder"));
        assertThat(outer.error()).isFalse();
        assertThat(outer.children().get(0).error()).isTrue();
    }

    @Test
    void spanAnExceptionOfAChildCallEscapesFromIsFailed() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, TOO_LONG);
        enter("check", 12 * MS);
        tracer.traceReturn(14 * MS);
        enter("lookup", 15 * MS);
        tracer.traceError(error, 18 * MS);
        tracer.traceError(error, 20 * MS);
        tracer.traceReturn(30 * MS);

        Span nested = span("reserve");
        assertThat(nested.error()).isTrue();
        assertThat(nested.exception().message()).isEqualTo("out of stock");
        MethodCall alone = CallTrees.of(nested);
        assertThat(alone.error()).isTrue();
        assertThat(alone.children()).extracting(MethodCall::error).containsExactly(false, true);

        assertThat(span("placeOrder").error()).isFalse();
        MethodCall outer = CallTrees.of(span("placeOrder"));
        assertThat(outer.error()).isFalse();
        MethodCall inTree = outer.children().get(0);
        assertThat(inTree.error()).isTrue();
        assertThat(inTree.children()).extracting(MethodCall::error).containsExactly(false, true);
    }

    @Test
    void callThatReturnedBeforeItsFrameBeganASentSpanIsNotInError() {
        enterSpan("placeOrder", 10 * MS, 0);
        enter("reserve", 11 * MS);
        enter("check", 12 * MS);
        tracer.traceReturn(14 * MS);
        begin(0);
        tracer.traceReturn(20 * MS);
        tracer.traceReturn(30 * MS);

        assertThat(CallTrees.of(span("reserve")).children()).singleElement()
                .satisfies(call -> assertThat(call.error()).isFalse());
    }
}
