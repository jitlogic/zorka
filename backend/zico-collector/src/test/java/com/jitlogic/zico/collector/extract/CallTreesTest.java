package com.jitlogic.zico.collector.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.TraceBuilder;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class CallTreesTest {

    private final TraceBuilder tb = new TraceBuilder(7);

    private static Call call(String method) {
        return Call.of("com.example.Svc", method, "()V");
    }

    private static Call span(String method, String type) {
        return call(method).begin(type, 1_700_000_000_000L);
    }

    private static String m(String method) {
        return "com.example.Svc." + method + "()";
    }

    private MethodCall tree(Call root) {
        List<Span> spans = Ingested.spans(tb, root);
        return CallTrees.of(spans.get(spans.size() - 1));
    }

    // --- happy path

    @Test
    void traces1GivesOneMethodCallWithItsAttributes() {
        List<Span> spans = Ingested.spans(Fixtures.traces1());

        MethodCall c = CallTrees.of(spans.get(0));

        assertThat(c.method()).isEqualTo("org.h2.jdbc.JdbcPreparedStatement.executeQuery()");
        assertThat(c.durationNs()).isEqualTo(15004167L);
        assertThat(c.offsetNs()).isZero();
        assertThat(c.error()).isFalse();
        assertThat(c.exception()).isNull();
        assertThat(c.children()).isEmpty();
        assertThat(c.attrs()).isEqualTo(spans.get(0).attrs()).hasSize(9);
        assertThat(c.attrs()).containsEntry("db.statement", "CALL SCHEMA()");
    }

    @Test
    void childrenComeInWireOrderWithOffsetsRelativeToTheRootStart() {
        Call root = span("root", "http").at(0, 1_000).child(
                call("a").at(100, 800).child(call("b").at(10, 100), call("b").at(200, 300)));

        MethodCall r = tree(root);

        assertThat(r.method()).isEqualTo(m("root"));
        assertThat(r.durationNs()).isEqualTo(1_000);
        assertThat(r.offsetNs()).isZero();
        MethodCall a = r.children().get(0);
        assertThat(a.method()).isEqualTo(m("a"));
        assertThat(a.offsetNs()).isEqualTo(100);
        assertThat(a.durationNs()).isEqualTo(800);
        assertThat(a.children()).extracting(MethodCall::offsetNs).containsExactly(110L, 300L);
        assertThat(a.children()).extracting(MethodCall::durationNs).containsExactly(100L, 300L);
        assertThat(a.children()).extracting(MethodCall::method).containsOnly(m("b"));
    }

    @Test
    void attributesGoToTheirMethodCallInWireOrderFirstValueWinsAndValuesAreStrings() {
        Call root = span("root", "http").attr("z", "1").attr("n", 42).attr("z", "2")
                .child(call("c").attr("child", "y"));

        MethodCall r = tree(root);

        assertThat(r.attrs()).containsExactly(Map.entry("z", "1"), Map.entry("n", "42"));
        assertThat(r.children().get(0).attrs()).containsExactly(Map.entry("child", "y"));
    }

    @Test
    void threeElementAttrWithTypeZeroLandsOnTheNearestSpanBeginningCall() {
        Call root = span("outer", "http").child(
                call("a").child(call("plain").raw((out, sym) -> out.traceAttr(0, sym.applyAsInt("k"), "v"))));

        MethodCall r = tree(root);

        assertThat(r.attrs()).containsEntry("k", "v");
        assertThat(r.children().get(0).children().get(0).attrs()).doesNotContainKey("k");
    }

    @Test
    void threeElementAttrWithTypeZeroLandsOnTheInnerOfNestedSpans() {
        Call root = span("outer", "http").child(span("inner", "db").child(
                call("plain").raw((out, sym) -> out.traceAttr(0, sym.applyAsInt("k"), "v"))));

        MethodCall r = tree(root);

        MethodCall inner = r.children().get(0);
        assertThat(inner.attrs()).containsEntry("k", "v");
        assertThat(r.attrs()).doesNotContainKey("k");
        assertThat(inner.children().get(0).attrs()).doesNotContainKey("k");
    }

    @Test
    void threeElementAttrWithATraceTypeOfBothNestedSpansLandsOnTheInnerOne() {
        Call root = span("outer", "http").child(span("inner", "http").child(
                call("plain").raw((out, sym) -> out.traceAttr(sym.applyAsInt("http"), sym.applyAsInt("k"), "v"))));

        MethodCall r = tree(root);

        MethodCall inner = r.children().get(0);
        assertThat(inner.attrs()).containsEntry("k", "v");
        assertThat(r.attrs()).doesNotContainKey("k");
    }

    @Test
    void threeElementAttrWithTheOuterTraceTypeLandsOnTheOuterSpan() {
        Call root = span("outer", "http").child(span("inner", "db").child(
                call("plain").raw((out, sym) -> out.traceAttr(sym.applyAsInt("http"), sym.applyAsInt("k"), 7))));

        MethodCall r = tree(root);

        assertThat(r.attrs()).containsEntry("k", "7");
        assertThat(r.children().get(0).attrs()).doesNotContainKey("k");
    }

    @Test
    void threeElementAttrWithAnUnmatchedTraceTypeLandsOnTheCurrentCall() {
        Call root = span("outer", "http").child(
                call("plain").raw((out, sym) -> out.traceAttr(sym.applyAsInt("jms"), sym.applyAsInt("k"), "v")));

        MethodCall r = tree(root);

        assertThat(r.attrs()).doesNotContainKey("k");
        assertThat(r.children().get(0).attrs()).containsEntry("k", "v");
    }

    @Test
    void undefinedMethodIdBecomesAPlaceholderWithoutException() {
        List<Span> spans = Ingested.spans(d -> d.stringRef(1, "http"), t -> {
            t.traceStart(0, 1000, 999);
            t.traceBegin(1_700_000_000_000L, 1, 77, 0);
            t.traceAttr(555, "x");
            t.traceAttr(0, 556, "y");
            t.traceEnd(0, 3000, 1, 0);
        });

        MethodCall r = CallTrees.of(spans.get(0));

        assertThat(r.method()).isEqualTo("<unknown>.<unknown:999>()");
        assertThat(r.exception()).isNull();
        assertThat(r.durationNs()).isEqualTo(2000);
        assertThat(r.attrs()).containsExactly(Map.entry("<unknown:555>", "x"), Map.entry("<unknown:556>", "y"));
    }

    // --- errors and exceptions

    private static ExceptionSpec ex(String msg) {
        return ExceptionSpec.of("java.lang.IllegalStateException", msg);
    }

    @Test
    void localTracerErrorSpanMarksOnlyTheRootAndTheExceptionHolders() {
        Call root = span("root", "http").flags(0x3108)
                .raw((out, sym) -> out.exception(50, sym.applyAsInt("java.io.IOException"), "cause", 0,
                        List.of(), null))
                .child(call("plain"),
                        call("holder").raw((out, sym) -> out.exception(51,
                                sym.applyAsInt("java.lang.RuntimeException"), "wrap", 50,
                                List.of(new int[] {sym.applyAsInt("com.example.Svc"), sym.applyAsInt("run"),
                                        sym.applyAsInt("Svc.java"), 3}), null))
                                .child(call("under")));

        MethodCall r = tree(root);

        MethodCall plain = r.children().get(0);
        MethodCall holder = r.children().get(1);
        assertThat(r.error()).isTrue();
        assertThat(plain.error()).isFalse();
        assertThat(holder.error()).isTrue();
        assertThat(holder.children().get(0).error()).isFalse();
        assertThat(r.exception().message()).isEqualTo("cause");
        ExceptionInfo e = holder.exception();
        assertThat(e.className()).isEqualTo("java.lang.RuntimeException");
        assertThat(e.message()).isEqualTo("wrap");
        assertThat(e.stack()).containsExactly("com.example.Svc.run (Svc.java:3)");
        assertThat(e.cause().className()).isEqualTo("java.io.IOException");
        assertThat(e.cause().message()).isEqualTo("cause");
        assertThat(MethodStats.of(r)).extracting(MethodStats::method, MethodStats::errors)
                .containsExactlyInAnyOrder(tuple(m("root"), 1), tuple(m("holder"), 1), tuple(m("plain"), 0),
                        tuple(m("under"), 0));
    }

    @Test
    void errorFlagWithoutSentMarkIsAnErrorWithSentMarkItIsNot() {
        Call root = span("root", "http").child(call("flag").flags(0x08), call("sent").flags(0x2108));

        MethodCall r = tree(root);

        assertThat(r.children().get(0).error()).isTrue();
        assertThat(r.children().get(1).error()).isFalse();
    }

    @Test
    void exceptionRefHoldsTheReferencedExceptionAndAnUnresolvableOneStillCountsAsHolding() {
        Call root = span("root", "http").child(
                call("a").exception(ex("orig")),
                call("b").raw((out, sym) -> out.exceptionRef(1)),
                call("c").raw((out, sym) -> out.exceptionRef(999)));

        MethodCall r = tree(root);

        assertThat(r.children().get(0).exception().message()).isEqualTo("orig");
        assertThat(r.children().get(1).error()).isTrue();
        assertThat(r.children().get(1).exception().message()).isEqualTo("orig");
        assertThat(r.children().get(2).error()).isTrue();
        assertThat(r.children().get(2).exception()).isNull();
    }

    @Test
    void aMethodCallsExceptionIsTheFirstItHolds() {
        Call root = span("root", "http").exception(ex("first")).child(call("a").exception(ex("child")));

        assertThat(tree(root).exception().message()).isEqualTo("first");
    }

    // --- nested Spans

    @Test
    void nestedSpanStoredSeparatelyHasItsOwnTreeAndItsCallsAlsoAppearInTheOuterOne() {
        Call root = span("outer", "http").child(call("a").child(
                span("inner", "db").flags(0x0108).child(call("b"))));

        List<Span> spans = Ingested.spans(tb, root);

        assertThat(spans).extracting(Span::method).containsExactly("inner", "outer");
        MethodCall inner = CallTrees.of(spans.get(0));
        assertThat(inner.method()).isEqualTo(m("inner"));
        assertThat(inner.children()).extracting(MethodCall::method).containsExactly(m("b"));
        MethodCall outer = CallTrees.of(spans.get(1));
        MethodCall nested = outer.children().get(0).children().get(0);
        assertThat(nested.method()).isEqualTo(m("inner"));
        assertThat(nested.children()).extracting(MethodCall::method).containsExactly(m("b"));
    }

    @Test
    void nestedSpanWithSentMarkStaysInTheOuterTree() {
        Call root = span("outer", "http").child(span("inner", "db").child(call("b")));

        List<Span> spans = Ingested.spans(tb, root);

        assertThat(spans).hasSize(1);
        MethodCall nested = CallTrees.of(spans.get(0)).children().get(0);
        assertThat(nested.method()).isEqualTo(m("inner"));
        assertThat(nested.children()).hasSize(1);
    }

    // --- payload kinds

    @Test
    void decodedPayloadGivesItsRootInstance() {
        MethodCall root = new MethodCall("x.y()", 5, 0, false, Map.of(), null, List.of());

        assertThat(CallTrees.of(Ingested.span(new DecodedPayload(root)))).isSameAs(root);
    }

    @Test
    void spanWithoutPayloadIsRejected() {
        assertThatThrownBy(() -> CallTrees.of(Ingested.span(null))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownPayloadTypeIsRejected() {
        assertThatThrownBy(() -> CallTrees.of(Ingested.span(() -> 1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decodingTwiceGivesEqualTrees() {
        Span s = Ingested.spans(tb, span("root", "http").child(call("a"))).get(0);

        assertThat(CallTrees.of(s)).isEqualTo(CallTrees.of(s)).isNotSameAs(CallTrees.of(s));
    }

    // --- corrupt data

    private static byte[] cbor(Consumer<TraceDataWriter> w) {
        CborDataWriter out = new CborDataWriter(256, 256);
        w.accept(new TraceDataWriter(out));
        return out.toByteArray();
    }

    @Test
    void truncatedGzipIsAnIllegalStateException() {
        Span s = Ingested.spans(tb, span("root", "http").child(call("a"))).get(0);
        CborPayload p = (CborPayload) s.payload();
        byte[] cut = Arrays.copyOf(p.traceData(), p.traceData().length / 2);

        assertThatThrownBy(() -> CallTrees.of(s.withPayload(new CborPayload(cut, p.symbolData()))))
                .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("corrupt payload: ");
    }

    @Test
    void garbageBytesAreAnIllegalStateException() {
        assertThatThrownBy(() -> CallTrees.of(Ingested.corrupt(new byte[] {1, 2, 3, (byte) 0xff, 0x7f, 9})))
                .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("corrupt payload: ");
    }

    @Test
    void notGzippedDataIsAnIllegalStateException() {
        Span s = Ingested.span(new CborPayload(new byte[] {1, 2, 3}, ZorkaUtil.gzip(new byte[0])));

        assertThatThrownBy(() -> CallTrees.of(s)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unclosedMethodCallsAreClosedWithDurationZero() {
        byte[] data = cbor(t -> {
            t.traceStart(0, 1000, 5);
            t.traceStart(0, 1100, 5);
            t.traceStart(0, 1200, 5);
        });

        MethodCall r = CallTrees.of(Ingested.corrupt(data));

        assertThat(r.durationNs()).isZero();
        assertThat(r.children()).hasSize(1);
        assertThat(r.children().get(0).offsetNs()).isEqualTo(100);
        assertThat(r.children().get(0).durationNs()).isZero();
        assertThat(r.children().get(0).children().get(0).offsetNs()).isEqualTo(200);
    }

    @Test
    void strayEventsOutsideAnyMethodCallAreIgnored() {
        byte[] data = cbor(t -> {
            t.traceEnd(0, 500, 1, 0);
            t.traceAttr(1, "lost");
            t.exceptionRef(7);
            t.traceBegin(1, 1, 1, 0);
            t.traceStart(0, 1000, 5);
            t.traceEnd(0, 3000, 1, 0);
            t.traceEnd(0, 4000, 1, 0);
            t.traceStart(0, 5000, 6);
            t.traceEnd(0, 6000, 1, 0);
        });

        MethodCall r = CallTrees.of(Ingested.corrupt(data));

        assertThat(r.durationNs()).isEqualTo(2000);
        assertThat(r.attrs()).isEmpty();
        assertThat(r.error()).isFalse();
    }

    @Test
    void dataWithoutAnyMethodCallIsAnIllegalStateException() {
        assertThatThrownBy(() -> CallTrees.of(Ingested.corrupt(cbor(t -> t.traceEnd(0, 1, 1, 0)))))
                .isInstanceOf(IllegalStateException.class).hasMessage("corrupt payload: no Method Call");
        assertThatThrownBy(() -> CallTrees.of(Ingested.corrupt(new byte[0])))
                .isInstanceOf(IllegalStateException.class);
    }

    // --- size and speed

    @Test
    void aDeepTreeDecodesWithoutRecursion() {
        int depth = 20_000;
        byte[] data = cbor(t -> {
            for (int i = 0; i < depth; i++) {
                t.traceStart(0, 1000 + i, 5);
            }
            for (int i = 0; i < depth; i++) {
                t.traceEnd(0, 100_000 + i, 1, 0);
            }
        });

        MethodCall r = CallTrees.of(Ingested.corrupt(data));

        int n = 0;
        for (MethodCall c = r; c != null; c = c.children().isEmpty() ? null : c.children().get(0)) {
            n++;
        }
        assertThat(n).isEqualTo(depth);
    }

    @Test
    void a5000CallSpanDecodesInUnderOneHundredMilliseconds() {
        Call root = span("root", "http");
        for (int i = 0; i < 50; i++) {
            Call mid = call("mid" + i);
            for (int j = 0; j < 99; j++) {
                mid.child(call("leaf" + j).attr("k", "v"));
            }
            root.child(mid);
        }
        Span s = Ingested.spans(tb, root).get(0);
        assertThat(s.recs()).isEqualTo(5001);
        CallTrees.of(s); // warm-up

        long best = Long.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            long t0 = System.nanoTime();
            MethodCall r = CallTrees.of(s);
            best = Math.min(best, System.nanoTime() - t0);
            assertThat(MethodStats.of(r).stream().mapToInt(MethodStats::calls).sum()).isEqualTo(5001);
        }
        assertThat(best).isLessThan(100_000_000L);
    }
}
