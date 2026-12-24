package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.TraceBuilder;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import java.time.Clock;
import java.time.Duration;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class SpanIndexingTest {

    private static final String SESSION = "5e55";
    private static final String TRACE_ID = "0123456789abcdef0123456789abcdef";

    private final RecordingStore store = new RecordingStore();
    private final AgentSessions sessions =
            new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    private final TraceBuilder tb = new TraceBuilder(7);

    private List<IngestResult> submit(Call root) {
        return RawDumpReplay.into(sessions, tb.encode(root).entries(SESSION, true));
    }

    private List<Span> index(Call root) {
        List<IngestResult> results = submit(root);
        assertThat(results).allSatisfy(r -> assertThat(r.status()).isEqualTo(IngestResult.Status.ACCEPTED));
        return store.spans();
    }

    private static Call call(String method) {
        return Call.of("com.example.Svc", method, "()V");
    }

    private static Call span(String method, String type) {
        return call(method).begin(type, 1_700_000_000_000L);
    }

    private static ExceptionSpec ex(String msg) {
        return ExceptionSpec.of("java.lang.IllegalStateException", msg).frame("com.example.Svc", "run", "Svc.java", 12);
    }

    /** agd defining {@code defs}, then a trc written by {@code trc}; returns the trc result. */
    private IngestResult raw(Consumer<TraceDataWriter> defs, Consumer<TraceDataWriter> trc) {
        CborDataWriter agd = new CborDataWriter(512, 512);
        defs.accept(new TraceDataWriter(agd));
        assertThat(sessions.submitAgd(SESSION, true, agd.toByteArray()).status())
                .isEqualTo(IngestResult.Status.ACCEPTED);
        CborDataWriter body = new CborDataWriter(512, 512);
        trc.accept(new TraceDataWriter(body));
        return sessions.submitTrc(SESSION, TRACE_ID, body.toByteArray());
    }

    // --- errors / error

    @Test
    void errorsCountsMethodCallsHoldingExceptionsAndRootErrorMarkMakesTheSpanAnError() {
        Call root = span("root", "http").flags(0x3000)
                .child(call("a").exception(ex("a")), call("b").exception(ex("b")), call("c"));

        Span s = index(root).get(0);

        assertThat(s.recs()).isEqualTo(4);
        assertThat(s.errors()).isEqualTo(2);
        assertThat(s.error()).isTrue();
    }

    @Test
    void rootEndingWithSentMarkOnlyAndNoExceptionIsNotAnError() {
        Span s = index(span("root", "http").flags(0x2000).child(call("a"))).get(0);

        assertThat(s.error()).isFalse();
        assertThat(s.errors()).isZero();
        assertThat(s.exception()).isNull();
    }

    @Test
    void rootHoldingAnExceptionIsAnErrorWhateverItsFlags() {
        Span s = index(span("root", "http").flags(0x2000).exception(ex("own"))).get(0);

        assertThat(s.error()).isTrue();
        assertThat(s.errors()).isEqualTo(1);
        assertThat(s.exception().message()).isEqualTo("own");
        assertThat(s.exception().className()).isEqualTo("java.lang.IllegalStateException");
        assertThat(s.exception().stack()).containsExactly("com.example.Svc.run (Svc.java:12)");
    }

    // --- nested Spans

    @Test
    void nestedSpanWithSentMarkIsNotEmittedButItsMethodCallsCount() {
        Call root = span("outer", "http").child(
                call("a").child(span("inner", "db").child(call("b"), call("c"))));

        List<Span> spans = index(root);

        assertThat(spans).hasSize(1);
        assertThat(spans.get(0).method()).isEqualTo("outer");
        assertThat(spans.get(0).recs()).isEqualTo(5);
    }

    /** Agents before 3.0 write the flags of a Span on each of its Method Calls. */
    @Test
    void spansInsideANestedSpanWithSentMarkAreLeftToItsOwnChunkWhicheverComesFirst() {
        Call inner = span("inner", "db").spanId(0x2222).flags(0x2108).child(
                call("a").flags(0x2108).child(span("short", "db").spanId(0x3333).flags(0x0108)));
        Call outer = span("outer", "http").spanId(0x1111).flags(0x2108).child(
                span("before", "db").spanId(0x4444).flags(0x0108), inner,
                span("after", "db").spanId(0x5555).flags(0x0108));

        assertThat(index(outer)).extracting(Span::method).containsExactly("before", "after", "outer");
        assertThat(store.spans().get(2).recs()).isEqualTo(6);

        assertThat(index(inner)).extracting(Span::method)
                .containsExactly("before", "after", "outer", "short", "inner");
        assertThat(store.spans().get(3).parentId()).isEqualTo(0x2222);
    }

    @Test
    void nestedSpanWithoutSentMarkIsEmittedFirstWithTheOuterSpanAsParent() {
        Call root = span("outer", "http").spanId(0x1111).child(
                call("a").child(span("inner", "db").spanId(0x2222).flags(0x0108).child(call("b"))));

        List<Span> spans = index(root);

        assertThat(spans).extracting(Span::method).containsExactly("inner", "outer");
        assertThat(spans.get(0).spanId()).isEqualTo(0x2222);
        assertThat(spans.get(0).parentId()).isEqualTo(0x1111);
        assertThat(spans.get(0).traceType()).isEqualTo("db");
        assertThat(spans.get(0).recs()).isEqualTo(2);
        assertThat(spans.get(1).parentId()).isZero();
        assertThat(spans.get(1).recs()).isEqualTo(4);
        assertThat(spans).extracting(Span::traceId).containsOnly(spans.get(1).traceId());
    }

    @Test
    void explicitParentIdOfNestedSpanIsKept() {
        Call root = span("outer", "http").spanId(0x1111).child(
                span("inner", "db").spanId(0x2222).parentId(0x9999).flags(0x0108));

        assertThat(index(root).get(0).parentId()).isEqualTo(0x9999);
    }

    @Test
    void nestedSpanPayloadIsItsOwnByteRangeInsideTheOuterOne() {
        Call root = span("outer", "http").spanId(1).traceId(TRACE_ID)
                .child(call("a"), span("inner", "db").spanId(2).flags(0x0108).child(call("b")));
        byte[] trc = tb.encode(root).trc();
        tb.reset();

        List<Span> spans = index(root);

        String inner = HexFormat.of().formatHex(ZorkaUtil.gunzip(((CborPayload) spans.get(0).payload()).traceData()));
        String outer = HexFormat.of().formatHex(ZorkaUtil.gunzip(((CborPayload) spans.get(1).payload()).traceData()));
        assertThat(outer).isEqualTo(HexFormat.of().formatHex(trc));
        assertThat(outer).contains(inner);
        assertThat(inner.length()).isLessThan(outer.length());
    }

    // --- durationNs, calls

    @Test
    void durationIsRootStopMinusRootStartEvenWithChildren() {
        Call root = span("root", "http").at(0, 5_000_000)
                .child(call("a").at(1_000, 2_000), call("b").at(3_000_000, 1_000_000));

        Span s = index(root).get(0);

        assertThat(s.durationNs()).isEqualTo(5_000_000);
        assertThat(s.calls()).isEqualTo(3);
    }

    @Test
    void callsIsTheRootTraceEndValueAsSent() {
        assertThat(index(span("root", "http").calls(42).child(call("a"))).get(0).calls()).isEqualTo(42);
    }

    @Test
    void metadataComesFromTheRootMethodAndTraceBegin() {
        Span s = index(span("root", "http").child(call("a"))).get(0);

        assertThat(s.klass()).isEqualTo("com.example.Svc");
        assertThat(s.method()).isEqualTo("root");
        assertThat(s.traceType()).isEqualTo("http");
        assertThat(s.tstamp()).isEqualTo(1_700_000_000_000L);
        assertThat(s.traceId()).hasSize(32);
    }

    // --- attributes

    @Test
    void attributesKeepWireOrderFirstValueWinsAndTypedValuesBecomeStrings() {
        Call root = span("root", "http").attr("z", "1").attr("n", 42).attr("a", "x").attr("z", "2")
                .child(call("c").attr("child", "y"));

        Span s = index(root).get(0);

        assertThat(s.attrs()).containsExactly(Map.entry("z", "1"), Map.entry("n", "42"), Map.entry("a", "x"),
                Map.entry("child", "y"));
    }

    @Test
    void threeElementAttrWithTypeZeroLandsOnTheNearestSpan() {
        Call root = span("outer", "http").child(span("inner", "db").flags(0x0108)
                .raw((out, sym) -> out.traceAttr(0, sym.applyAsInt("k"), "v")));

        List<Span> spans = index(root);

        assertThat(spans.get(0).attrs()).containsEntry("k", "v");
        assertThat(spans.get(1).attrs()).doesNotContainKey("k");
    }

    @Test
    void threeElementAttrWithOuterTraceTypeLandsOnTheOuterSpan() {
        Call root = span("outer", "http").child(span("inner", "db").flags(0x0108)
                .raw((out, sym) -> out.traceAttr(sym.applyAsInt("http"), sym.applyAsInt("k"), 7)));

        List<Span> spans = index(root);

        assertThat(spans.get(0).attrs()).doesNotContainKey("k");
        assertThat(spans.get(1).attrs()).containsEntry("k", "7");
    }

    @Test
    void threeElementAttrWithUnmatchedTraceTypeLandsOnTheCurrentSpan() {
        Call root = span("outer", "http").child(span("inner", "db").flags(0x0108)
                .raw((out, sym) -> out.traceAttr(sym.applyAsInt("jms"), sym.applyAsInt("k"), "v")));

        assertThat(index(root).get(0).attrs()).containsEntry("k", "v");
    }

    // --- exceptions

    @Test
    void spanExceptionIsTheFirstInTheSpanWhenTheRootHasNone() {
        Call root = span("root", "http").child(call("a").exception(ex("first")), call("b").exception(ex("second")));

        assertThat(index(root).get(0).exception().message()).isEqualTo("first");
    }

    @Test
    void rootsOwnExceptionWinsOverEarlierOnes() {
        Call root = span("root", "http").exception(ex("own")).child(call("a").exception(ex("child")));

        assertThat(index(root).get(0).exception().message()).isEqualTo("own");
    }

    @Test
    void exceptionRefCountsAsHoldingThatException() {
        // TraceBuilder numbers exceptions from 1 in write order: call a's is 1.
        Call root = span("root", "http").flags(0x2000).child(
                call("a").exception(ex("orig")),
                call("b").raw((out, sym) -> out.exceptionRef(1)));

        Span s = index(root).get(0);

        assertThat(s.errors()).isEqualTo(2);
        assertThat(s.exception().message()).isEqualTo("orig");
    }

    @Test
    void exceptionRefAsTheRootsOwnResolvesTheReferencedException() {
        Call root = span("outer", "http").child(
                call("a").exception(ex("orig")),
                span("inner", "db").flags(0x0108).raw((out, sym) -> out.exceptionRef(1)));

        Span inner = index(root).get(0);

        assertThat(inner.method()).isEqualTo("inner");
        assertThat(inner.error()).isTrue();
        assertThat(inner.exception().message()).isEqualTo("orig");
    }

    @Test
    void exceptionCauseResolvesByIdWithinThePost() {
        Call root = span("outer", "http").child(
                call("a").raw((out, sym) -> out.exception(50, sym.applyAsInt("java.io.IOException"), "disk", 0,
                        List.of(), null)),
                span("inner", "db").flags(0x0108).raw((out, sym) -> out.exception(51,
                        sym.applyAsInt("java.lang.RuntimeException"), "wrap", 50,
                        List.of(new int[] {sym.applyAsInt("com.example.Svc"), sym.applyAsInt("run"),
                                sym.applyAsInt("Svc.java"), 3}), null)));

        ExceptionInfo e = index(root).get(0).exception();

        assertThat(e.className()).isEqualTo("java.lang.RuntimeException");
        assertThat(e.message()).isEqualTo("wrap");
        assertThat(e.stack()).containsExactly("com.example.Svc.run (Svc.java:3)");
        assertThat(e.cause().className()).isEqualTo("java.io.IOException");
        assertThat(e.cause().message()).isEqualTo("disk");
    }

    // --- unknown Symbols, definitions inside trc, wire forms the Local Tracer never sends

    @Test
    void undefinedMethodAndUnknownSymbolsBecomePlaceholders() {
        IngestResult r = raw(d -> d.stringRef(1, "http"), t -> {
            t.traceStart(0, 1000, 999);
            t.traceBegin(1_700_000_000_000L, 1, 77, 0);
            t.traceAttr(555, "x");
            t.traceAttr(1, 556, "y");
            t.traceEnd(0, 3000, 1, 0);
        });

        assertThat(r).isEqualTo(IngestResult.accepted(1));
        Span s = store.spans().get(0);
        assertThat(s.klass()).isEqualTo("<unknown>");
        assertThat(s.method()).isEqualTo("<unknown:999>");
        assertThat(s.attrs()).containsExactly(Map.entry("<unknown:555>", "x"), Map.entry("<unknown:556>", "y"));
        assertThat(s.durationNs()).isEqualTo(2000);
    }

    @Test
    void unknownTraceTypeBecomesPlaceholder() {
        raw(d -> { }, t -> {
            t.traceStart(0, 1000, 5);
            t.traceBegin(1L, 321, 77, 0);
            t.traceEnd(0, 3000, 1, 0);
        });

        assertThat(store.spans().get(0).traceType()).isEqualTo("<unknown:321>");
    }

    @Test
    void symbolsAndMethodsDefinedInsideTrcAreUsed() {
        IngestResult r = raw(d -> { }, t -> {
            t.stringRef(900, "com.example.X");
            t.stringRef(901, "run");
            t.stringRef(902, "()V");
            t.stringRef(903, "job");
            t.methodRef(77, 900, 901, 902);
            t.traceStart(0, 1000, 77);
            t.traceBegin(1L, 903, 5, 0);
            t.traceEnd(0, 3000, 1, 0);
        });

        assertThat(r).isEqualTo(IngestResult.accepted(1));
        Span s = store.spans().get(0);
        assertThat(s.klass()).isEqualTo("com.example.X");
        assertThat(s.method()).isEqualTo("run");
        assertThat(s.traceType()).isEqualTo("job");
    }

    @Test
    void topLevelMethodCallsWithoutTraceBeginGiveNoSpanAndTheirAttrsAreDropped() {
        IngestResult r = raw(d -> { }, t -> {
            t.traceStart(0, 1000, 5);
            t.traceAttr(1, "dropped");
            t.traceStart(0, 1100, 5);
            t.traceEnd(0, 1200, 1, 0);
            t.traceEnd(0, 3000, 2, 0);
        });

        assertThat(r).isEqualTo(IngestResult.accepted(0));
        assertThat(store.spans()).isEmpty();
    }

    @Test
    void secondTraceBeginInTheSameMethodCallIsIgnored() {
        IngestResult r = raw(d -> d.stringRef(1, "http"), t -> {
            t.traceStart(0, 1000, 5);
            t.traceBegin(1L, 1, 77, 0);
            t.traceBegin(2L, 1, 88, 0);
            t.traceEnd(0, 3000, 1, 0);
        });

        assertThat(r).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans().get(0).spanId()).isEqualTo(77);
    }

    @Test
    void twoElementTraceEndAndNegativeIdsAreTolerated() {
        IngestResult r = raw(d -> d.stringRef(1, "http"), t -> {
            t.traceStart(0, 1000, 5);
            t.traceBegin(1L, 1, -77, 0);
            t.traceEnd(0, 3000, 1, 0); // flags 0 is written as 3 elements; a 2-element form follows
        });
        assertThat(r).isEqualTo(IngestResult.accepted(1));

        // [TAG_TRACE_START] [_ 1000 5 ... [TAG_TRACE_END][2 elements: 3000 1] BREAK
        CborDataWriter w = new CborDataWriter(64, 64);
        new TraceDataWriter(w).traceStart(0, 1000, 5);
        w.writeTag(0x05);
        w.write(0x80 + 3);
        w.writeLong(1L);
        w.writeInt(1);
        w.writeLong(-5L);
        w.writeTag(0x04);
        w.write(0x80 + 2);
        w.writeLong(3000);
        w.writeLong(1);
        w.write(0xff);
        assertThat(sessions.submitTrc(SESSION, TRACE_ID, w.toByteArray())).isEqualTo(IngestResult.accepted(1));

        assertThat(store.spans()).extracting(Span::spanId).containsExactly(-77L, -5L);
        assertThat(Span.hex(store.spans().get(1).spanId())).isEqualTo("fffffffffffffffb");
    }
}
