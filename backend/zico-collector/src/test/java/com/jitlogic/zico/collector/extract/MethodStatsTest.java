package com.jitlogic.zico.collector.extract;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MethodStatsTest {

    private final TraceBuilder tb = new TraceBuilder(7);

    private static Call call(String method) {
        return Call.of("com.example.Svc", method, "()V");
    }

    private static Call span(String method, String type) {
        return call(method).begin(type, 1_700_000_000_000L);
    }

    private static MethodCall mc(String method, long ns, boolean error, MethodCall... children) {
        return new MethodCall(method, ns, 0, error, Map.of(), null, List.of(children));
    }

    private static MethodStats stats(List<MethodStats> all, String method) {
        return all.stream().filter(s -> s.method().equals("com.example.Svc." + method + "()")).findFirst().orElseThrow();
    }

    @Test
    void traces1HasASingleEntry() {
        Span s = Ingested.spans(Fixtures.traces1()).get(0);

        List<MethodStats> stats = MethodStats.of(CallTrees.of(s));

        assertThat(stats).containsExactly(new MethodStats("org.h2.jdbc.JdbcPreparedStatement.executeQuery()", 1, 0,
                15004167L, 15004167L, 15004167L, 15004167L));
    }

    @Test
    void methodCalledTwiceUnderOneParentAggregatesCorrectly() {
        Call root = span("root", "http").at(0, 1_000).child(
                call("a").at(100, 800).child(call("b").at(10, 100), call("b").at(200, 300)));

        List<MethodStats> stats = MethodStats.of(CallTrees.of(Ingested.spans(tb, root).get(0)));

        assertThat(stats).hasSize(3);
        assertThat(stats.get(0).method()).endsWith("root()");
        assertThat(stats(stats, "b")).isEqualTo(
                new MethodStats("com.example.Svc.b()", 2, 0, 400, 100, 300, 200));
    }

    @Test
    void averageIsTotalOverCallsNotOverAnythingElse() {
        MethodCall root = mc("r()", 10, false, mc("x()", 1, false), mc("x()", 2, false), mc("x()", 4, false));

        MethodStats x = MethodStats.of(root).stream().filter(s -> s.method().equals("x()")).findFirst().orElseThrow();

        assertThat(x).isEqualTo(new MethodStats("x()", 3, 0, 7, 1, 4, 2));
    }

    @Test
    void recursiveCallsAreCountedEachTimeAndTheirDurationsAreSummed() {
        MethodCall root = mc("a()", 100, false, mc("a()", 60, false, mc("a()", 20, false)));

        assertThat(MethodStats.of(root)).containsExactly(new MethodStats("a()", 3, 0, 180, 20, 100, 60));
    }

    @Test
    void errorsCountTheMethodCallsInError() {
        MethodCall root = mc("r()", 10, true, mc("x()", 1, true), mc("x()", 2, false), mc("x()", 4, true));

        List<MethodStats> stats = MethodStats.of(root);

        assertThat(stats).extracting(MethodStats::method, MethodStats::errors).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("r()", 1), org.assertj.core.groups.Tuple.tuple("x()", 2));
    }

    @Test
    void sortedByTotalDescendingThenMethodAscending() {
        MethodCall root = mc("r()", 100, false,
                mc("b()", 30, false), mc("a()", 30, false), mc("c()", 50, false), mc("a()", 0, false));

        assertThat(MethodStats.of(root)).extracting(MethodStats::method).containsExactly("r()", "c()", "a()", "b()");
    }

    @Test
    void errorsOfALocalTracerSpanMatchTheHoldersAndTheRoot() {
        Call root = span("root", "http").flags(0x3108).child(
                call("ok"), call("bad").exception(ExceptionSpec.of("java.lang.Error", "x")), call("ok"));

        List<MethodStats> stats = MethodStats.of(CallTrees.of(Ingested.spans(tb, root).get(0)));

        assertThat(stats(stats, "root").errors()).isEqualTo(1);
        assertThat(stats(stats, "bad").errors()).isEqualTo(1);
        assertThat(stats(stats, "ok").errors()).isZero();
        assertThat(stats(stats, "ok").calls()).isEqualTo(2);
    }

    @Test
    void aNestedSpanStoredSeparatelyHasNonEmptyStatsOfItsOwn() {
        Call root = span("outer", "http").child(
                span("inner", "db").flags(0x0108).child(call("b"), call("b")));

        List<Span> spans = Ingested.spans(tb, root);

        List<MethodStats> inner = MethodStats.of(CallTrees.of(spans.get(0)));
        assertThat(inner).extracting(MethodStats::method).containsExactlyInAnyOrder(
                "com.example.Svc.inner()", "com.example.Svc.b()");
        assertThat(stats(inner, "b").calls()).isEqualTo(2);
        assertThat(MethodStats.of(CallTrees.of(spans.get(1)))).hasSize(3);
    }

    @Test
    void aDeepTreeIsWalkedWithoutRecursion() {
        MethodCall c = mc("leaf()", 1, false);
        for (int i = 0; i < 50_000; i++) {
            c = mc("n()", 1, false, c);
        }

        assertThat(MethodStats.of(c)).extracting(MethodStats::calls).containsExactlyInAnyOrder(50_000, 1);
    }
}
