package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * A nested Span too short to be sent on its own travels in the chunk of every sent Span around it, and is stored once:
 * from the chunk of the innermost one. From chunks the agent's Local Tracer produced.
 */
class NestedSpanStoredOnceTest extends LocalTracerSupport {

    /** Minimum trace time no Span of these tests reaches. */
    private static final long TOO_LONG = 500 * MS;

    private void returnAt(long... tstamps) {
        for (long t : tstamps) {
            tracer.traceReturn(t);
        }
    }

    private List<String> stored() {
        return store.spans().stream().map(Span::method).toList();
    }

    private void assertParent(String child, String parent) {
        assertThat(span(child).parentId()).as("parent of %s", child).isEqualTo(span(parent).spanId());
    }

    /** The Call Tree of a stored Span: {@code method(child child)}, {@code !} after a Method Call in error. */
    private String tree(String method) {
        return render(CallTrees.of(span(method)));
    }

    private static String render(MethodCall call) {
        String children = call.children().stream().map(NestedSpanStoredOnceTest::render).collect(Collectors.joining(" "));
        String name = call.method().replace("com.example.Orders.", "").replace("()", "");
        return name + (call.error() ? "!" : "") + (children.isEmpty() ? "" : "(" + children + ")");
    }

    @Test
    void shortSpanInASentNestedSpanIsStoredOnceWithThatSpanAsParent() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("a", 11 * MS, 0);
        enterSpan("b", 12 * MS, TOO_LONG);
        enter("leaf", 13 * MS);
        returnAt(15 * MS, 20 * MS, 30 * MS, 40 * MS);

        assertThat(stored()).containsExactly("b", "a", "root");
        assertParent("b", "a");
        assertThat(tree("b")).isEqualTo("b(leaf)");
        assertThat(tree("a")).isEqualTo("a(b(leaf))");
        assertThat(tree("root")).isEqualTo("root(a(b(leaf)))");
    }

    @Test
    void shortSpanWithoutASentNestedSpanAroundItIsStoredOnce() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("before", 11 * MS, TOO_LONG);
        returnAt(13 * MS);
        enterSpan("a", 14 * MS, 0);
        enterSpan("b", 15 * MS, TOO_LONG);
        returnAt(17 * MS, 20 * MS);
        enterSpan("after", 21 * MS, TOO_LONG);
        returnAt(23 * MS, 40 * MS);

        assertThat(stored()).containsExactly("b", "a", "before", "after", "root");
        assertParent("b", "a");
        assertParent("before", "root");
        assertParent("after", "root");
        assertThat(tree("root")).isEqualTo("root(before a(b) after)");
    }

    @Test
    void severalLevelsOfSentAndShortSpansGiveOneEntryEach() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("short1", 11 * MS, TOO_LONG);
        enterSpan("a", 12 * MS, 0);
        enterSpan("short2", 13 * MS, TOO_LONG);
        enterSpan("c", 14 * MS, 0);
        enterSpan("short3", 15 * MS, TOO_LONG);
        enterSpan("short4", 16 * MS, TOO_LONG);
        returnAt(18 * MS, 20 * MS, 22 * MS, 24 * MS, 26 * MS, 28 * MS, 30 * MS);

        assertThat(stored()).containsExactly("short4", "short3", "c", "short2", "a", "short1", "root");
        assertParent("short4", "short3");
        assertParent("short3", "c");
        assertParent("short2", "a");
        assertParent("short1", "root");
        assertThat(tree("root")).isEqualTo("root(short1(a(short2(c(short3(short4))))))");
    }

    @Test
    void spansWithADistributedTraceContextAreStoredOnceInOneTrace() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("a", 11 * MS, 0);
        enterSpan("b", 12 * MS, TOO_LONG);
        tracer.currentSpanContext();
        returnAt(20 * MS, 30 * MS, 40 * MS);

        assertThat(stored()).containsExactly("b", "a", "root");
        assertParent("b", "a");
        assertParent("a", "root");
        assertThat(store.spans()).extracting(Span::traceId).containsOnly(span("root").traceId());
    }

    @Test
    void errorsOfTheSpansAroundAShortFailedSpanStay() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("a", 11 * MS, 0);
        enterSpan("b", 12 * MS, TOO_LONG);
        tracer.traceError(new IllegalStateException("out of stock"), 20 * MS);
        returnAt(30 * MS, 40 * MS);

        assertThat(stored()).containsExactly("b", "a", "root");
        assertThat(store.spans()).extracting(Span::error).containsExactly(true, false, false);
        assertThat(store.spans()).extracting(Span::errors).containsExactly(1, 1, 1);
        assertThat(span("root").recs()).isEqualTo(3);
        assertThat(span("root").exception().message()).isEqualTo("out of stock");
        assertThat(tree("root")).isEqualTo("root(a(b!))");
    }
}
