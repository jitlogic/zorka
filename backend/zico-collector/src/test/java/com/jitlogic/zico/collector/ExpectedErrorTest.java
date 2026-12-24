package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import org.junit.jupiter.api.Test;

/** A Span whose exception the agent marked expected, from chunks the agent's Local Tracer produced. */
class ExpectedErrorTest extends LocalTracerSupport {

    private final Exception error = new IllegalStateException("out of stock");

    @Test
    void sentSpanWithAnExpectedExceptionIsNotFailedAndShowsTheException() {
        enterSpan("reserve", 10 * MS, 0);
        tracer.markErrorExpected();
        tracer.traceError(error, 20 * MS);

        Span span = span("reserve");
        assertThat(span.error()).isFalse();
        assertThat(span.exception().message()).isEqualTo("out of stock");
        MethodCall root = CallTrees.of(span);
        assertThat(root.error()).isFalse();
        assertThat(root.exception().message()).isEqualTo("out of stock");
    }

    @Test
    void sentSpanWithoutTheCallIsFailed() {
        enterSpan("reserve", 10 * MS, 0);
        tracer.traceError(error, 20 * MS);

        assertThat(span("reserve").error()).isTrue();
        assertThat(CallTrees.of(span("reserve")).error()).isTrue();
    }

    @Test
    void shortNestedSpanWithAnExpectedExceptionIsNotFailedAndShowsTheException() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, 500 * MS);
        enter("lookup", 11 * MS);
        tracer.traceReturn(18 * MS);
        tracer.markErrorExpected();
        tracer.traceError(error, 19 * MS);
        tracer.traceReturn(20 * MS);

        assertThat(store.spans()).extracting(Span::method).containsExactlyInAnyOrder("placeOrder", "reserve");
        Span nested = span("reserve");
        assertThat(nested.error()).isFalse();
        assertThat(nested.exception().message()).isEqualTo("out of stock");
        assertThat(CallTrees.of(nested).children()).singleElement()
                .satisfies(call -> assertThat(call.error()).isFalse());

        assertThat(span("placeOrder").error()).isFalse();
        MethodCall inTree = CallTrees.of(span("placeOrder")).children().get(0);
        assertThat(inTree.error()).isFalse();
        assertThat(inTree.exception().message()).isEqualTo("out of stock");
    }

    @Test
    void enclosingSpanTheExceptionEscapesFromIsFailed() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, 500 * MS);
        tracer.markErrorExpected();
        tracer.traceError(error, 19 * MS);
        tracer.traceError(error, 20 * MS);

        assertThat(span("reserve").error()).isFalse();
        assertThat(span("placeOrder").error()).isTrue();
        assertThat(CallTrees.of(span("placeOrder")).error()).isTrue();
    }
}
