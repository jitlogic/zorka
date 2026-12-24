package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * An exception that passes through several Method Calls puts only the one that threw it in error, and those that begin a
 * Span it left. From chunks the agent's Local Tracer produced.
 */
class PassedExceptionTest extends LocalTracerSupport {

    /** Minimum trace time no nested Span of these tests reaches. */
    private static final long TOO_LONG = 500 * MS;

    private final Exception error = new IllegalStateException("out of stock");

    private long clock;

    private long tick() {
        clock += 10 * MS;
        return clock;
    }

    private void enterAll(String... methods) {
        for (String method : methods) {
            enter(method, tick());
        }
    }

    /** The {@code calls} innermost Method Calls end with {@code e}. */
    private void fail(Throwable e, int calls) {
        for (int i = 0; i < calls; i++) {
            tracer.traceError(e, tick());
        }
    }

    private void ret() {
        tracer.traceReturn(tick());
    }

    /** Methods in error in the Call Tree of the Span {@code method} begins, callers first. */
    private List<String> inError(String method) {
        List<String> ret = new ArrayList<>();
        collect(CallTrees.of(span(method)), ret);
        return ret;
    }

    private static void collect(MethodCall call, List<String> ret) {
        if (call.error()) {
            ret.add(call.method().replaceAll(".*\\.(\\w+)\\(\\)", "$1"));
        }
        call.children().forEach(c -> collect(c, ret));
    }

    @Test
    void onlyTheThrowingCallIsInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "c", "d", "thrower");
        fail(error, 5);
        ret();

        assertThat(inError("root")).containsExactly("thrower");
        assertThat(span("root").error()).isFalse();
        assertThat(span("root").errors()).isEqualTo(1);
    }

    @Test
    void callThatWrapsTheExceptionIsInErrorAndItsCallersAreNot() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "wrapper", "c", "d", "thrower");
        fail(error, 3);
        fail(new RuntimeException("order failed", error), 3);
        ret();

        assertThat(inError("root")).containsExactly("wrapper", "thrower");
    }

    @Test
    void callThatThrowsAnotherExceptionIsInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "other", "c", "thrower");
        fail(error, 2);
        fail(new RuntimeException("unrelated"), 3);
        ret();

        assertThat(inError("root")).containsExactly("other", "thrower");
    }

    @Test
    void sameExceptionThrownAgainByALaterCallMarksThatCallToo() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "thrower");
        fail(error, 3);
        enterAll("c", "d", "again");
        fail(error, 3);
        ret();

        assertThat(inError("root")).containsExactly("thrower", "again");
    }

    @Test
    void callThatThrowsACaughtExceptionAfterAnotherCallReturnedIsInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "retry", "b", "thrower");
        fail(error, 2);
        enterAll("cleanup");
        ret();
        fail(error, 2);
        ret();

        assertThat(inError("root")).containsExactly("retry", "thrower");
    }

    @Test
    void caughtExceptionDoesNotHideTheOneOfAnotherFailedCall() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "first");
        fail(error, 2);
        enterAll("c", "d", "second");
        fail(new RuntimeException("second"), 4);
        ret();

        assertThat(inError("root")).containsExactly("first", "second");
    }

    @Test
    void callersOfASentSpanAreNotInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b", "c");
        enterSpan("sent", tick(), 0);
        enterAll("d", "e", "thrower");
        fail(error, 7);
        ret();

        assertThat(inError("sent")).containsExactly("sent", "thrower");
        assertThat(inError("root")).containsExactly("sent", "thrower");
        assertThat(span("sent").error()).isTrue();
        assertThat(span("root").error()).isFalse();
    }

    @Test
    void callersOfASentSpanThatThrewItselfAreNotInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "b");
        enterSpan("sent", tick(), 0);
        fail(error, 3);
        ret();

        assertThat(inError("root")).containsExactly("sent");
    }

    @Test
    void callThatWrapsTheExceptionOfASentSpanIsInError() {
        enterSpan("root", tick(), 0);
        enterAll("a", "wrapper", "b");
        enterSpan("sent", tick(), 0);
        fail(error, 2);
        fail(new RuntimeException("order failed", error), 2);
        ret();

        assertThat(inError("root")).containsExactly("wrapper", "sent");
    }

    @Test
    void everySentSpanTheExceptionLeftIsFailedAndShowsIt() {
        assertBothSpansShowTheException(0);
    }

    @Test
    void everyShortNestedSpanTheExceptionLeftIsFailedAndShowsIt() {
        assertBothSpansShowTheException(TOO_LONG);
    }

    private void assertBothSpansShowTheException(long minimumTimeOfNested) {
        enterSpan("root", tick(), 0);
        enterAll("a", "b");
        enterSpan("nested", tick(), minimumTimeOfNested);
        enterAll("caught");
        fail(new RuntimeException("caught before"), 1);
        enterAll("c", "d", "thrower");
        fail(error, 7);

        assertThat(inError("root")).containsExactly("root", "nested", "caught", "thrower");
        assertThat(inError("nested")).containsExactly("nested", "caught", "thrower");
        for (String method : List.of("root", "nested")) {
            assertThat(span(method).error()).isTrue();
            assertThat(span(method).exception().message()).isEqualTo("out of stock");
        }
    }

    @Test
    void spanShowsTheExceptionThatLeftItNotOneItCaughtBefore() {
        enterSpan("root", tick(), 0);
        enterAll("caught");
        fail(new RuntimeException("caught before"), 1);
        enterAll("thrower");
        fail(error, 2);

        assertThat(span("root").exception().message()).isEqualTo("out of stock");
        assertThat(inError("root")).containsExactly("root", "caught", "thrower");
    }
}
