package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class TraceBuilderTest {

    private static final String WEB = "app.Web.handle()V";
    private static final String SVC = "app.Svc.run()V";

    private static Call web() {
        return Call.of("app.Web", "handle", "()V").at(0, 1000).begin("http", 1000L).spanId(11);
    }

    private static Call svc() {
        return Call.of("app.Svc", "run", "()V");
    }

    private static List<String> events(Submission s) {
        return TraceEvents.decode(s.agd(), s.trc());
    }

    // --- AC 4: data set -------------------------------------------------------------------------------------------

    @Test
    void spanWithThreeLevelsOfNestedCallsInheritsDefaultFlags() {
        Call root = web().child(
                svc().at(100, 800).child(
                        Call.of("app.Dao", "query", "()V").at(50, 500).child(
                                Call.of("app.Db", "exec", "()V").at(10, 100))));

        Submission s = new TraceBuilder().encode(root);

        assertThat(events(s)).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Svc", "STRING run", "METHOD " + SVC,
                "STRING app.Dao", "STRING query", "METHOD app.Dao.query()V",
                "STRING app.Db", "STRING exec", "METHOD app.Db.exec()V",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "START " + SVC + " +100",
                "START app.Dao.query()V +150",
                "START app.Db.exec()V +160",
                "END +260 calls=1 flags=0x2108",
                "END +650 calls=2 flags=0x2108",
                "END +900 calls=3 flags=0x2108",
                "END +1000 calls=4 flags=0x2108");
        assertThat(s.spanIds()).containsExactly(11L);
    }

    @Test
    void exceptionWithTwoFramesOnAnInnerCall() {
        Call root = web().child(
                svc().at(100, 500).exception(ExceptionSpec.of("java.io.IOException", "disk full")
                        .frame("app.Svc", "run", "Svc.java", 42)
                        .frame("app.Web", "handle", "Web.java", 7)));

        Submission s = new TraceBuilder().encode(root);

        assertThat(events(s)).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Svc", "STRING run", "METHOD " + SVC,
                "STRING Svc.java", "STRING Web.java", "STRING java.io.IOException",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "START " + SVC + " +100",
                "EXC 1 java.io.IOException \"disk full\" cause=0 "
                        + "[app.Svc.run(Svc.java:42), app.Web.handle(Web.java:7)]",
                "END +600 calls=1 flags=0x2108",
                "END +1000 calls=2 flags=0x2108");
    }

    @Test
    void nestedSpansWithDefaultAndExplicitFlags() {
        Call root = web().child(
                Call.of("app.Dao", "query", "()V").at(100, 200).begin("db", 1001L).spanId(12).parentId(11)
                        .child(Call.of("app.Db", "exec", "()V").at(10, 50)),
                Call.of("app.Dao", "update", "()V").at(400, 300).begin("db", 1002L).spanId(13).parentId(11)
                        .flags(0x108)
                        .child(Call.of("app.Db", "exec", "()V").at(10, 50)));

        Submission s = new TraceBuilder().encode(root);

        assertThat(events(s)).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Dao", "STRING query", "METHOD app.Dao.query()V",
                "STRING db",
                "STRING app.Db", "STRING exec", "METHOD app.Db.exec()V",
                "STRING update", "METHOD app.Dao.update()V",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "START app.Dao.query()V +100",
                "BEGIN 1001 db span=12 parent=11",
                "START app.Db.exec()V +110",
                "END +160 calls=1 flags=0x2108",
                "END +300 calls=2 flags=0x2108",
                "START app.Dao.update()V +400",
                "BEGIN 1002 db span=13 parent=11",
                "START app.Db.exec()V +410",
                "END +460 calls=1 flags=0x108",
                "END +700 calls=2 flags=0x108",
                "END +1000 calls=5 flags=0x2108");
        assertThat(s.spanIds()).containsExactly(11L, 12L, 13L);
    }

    @Test
    void errorMarksTheSpanAndItsCalls() {
        Call root = web().at(0, 100).error().child(svc().at(10, 20));

        assertThat(events(new TraceBuilder().encode(root))).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Svc", "STRING run", "METHOD " + SVC,
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "START " + SVC + " +10",
                "END +30 calls=1 flags=0x3108",
                "END +100 calls=2 flags=0x3108");
    }

    @Test
    void rootExceptionMarksTheSpanAsError() {
        Call root = web().at(0, 100).exception(ExceptionSpec.of("java.lang.IllegalStateException", null))
                .child(svc().at(10, 20));

        assertThat(events(new TraceBuilder().encode(root))).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Svc", "STRING run", "METHOD " + SVC,
                "STRING java.lang.IllegalStateException",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "START " + SVC + " +10",
                "END +30 calls=1 flags=0x3108",
                "EXC 1 java.lang.IllegalStateException \"null\" cause=0 []",
                "END +100 calls=2 flags=0x3108");
    }

    @Test
    void parentIdIsWrittenIntoTraceBegin() {
        Call root = web().at(0, 100).parentId(7);

        assertThat(events(new TraceBuilder().encode(root))).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=7",
                "END +100 calls=1 flags=0x2108");
    }

    @Test
    void zeroFlagsGiveTwoElementTraceEnd() {
        Call root = web().at(0, 100).flags(0).child(svc().at(10, 20));

        Submission s = new TraceBuilder().encode(root);

        assertThat(TraceEvents.decode(s.agd(), s.trc())).endsWith(
                "START " + SVC + " +10",
                "END +30 calls=1 flags=0x0",
                "END +100 calls=2 flags=0x0");
        // TRACE_END is tag 0xC4; a 2-element array header is 0x82, a 3-element one 0x83.
        assertThat(countPairs(s.trc(), 0xC4, 0x82)).isEqualTo(2);
        assertThat(countPairs(s.trc(), 0xC4, 0x83)).isZero();
    }

    @Test
    void explicitFlagsOnAnInnerCallDoNotReachItsChildren() {
        Call root = web().child(svc().at(10, 50).flags(0).child(Call.of("app.Db", "exec", "()V").at(5, 10)));

        assertThat(events(new TraceBuilder().encode(root))).endsWith(
                "START " + SVC + " +10",
                "START app.Db.exec()V +15",
                "END +25 calls=1 flags=0x2108",
                "END +60 calls=2 flags=0x0",
                "END +1000 calls=3 flags=0x2108");
    }

    @Test
    void typedAttributesKeepTheirType() {
        Call root = web().at(0, 100).attr("count", 42L).attr("ratio", (Object) 7).attr("name", "x");

        assertThat(events(new TraceBuilder().encode(root))).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING count", "STRING ratio", "STRING name",
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "ATTR count=42:Long",
                "ATTR ratio=7:Long",
                "ATTR name=x",
                "END +100 calls=1 flags=0x2108");
    }

    @Test
    void nullStringAttributeIsWrittenAsTheAgentDoes() {
        Call root = web().at(0, 100).attr("user", (String) null).attr("raw", (Object) null);

        assertThat(events(new TraceBuilder().encode(root))).contains("ATTR user=null", "ATTR raw=null:null");
    }

    @Test
    void rawEventsWriteThreeElementAttrAndExceptionRef() {
        Call root = web().at(0, 100)
                .attr("component", "http")
                .raw((out, symbol) -> {
                    out.traceAttr(symbol.applyAsInt("http"), symbol.applyAsInt("status"), "500");
                    out.exceptionRef(1);
                })
                .child(svc().at(10, 20));

        assertThat(events(new TraceBuilder().encode(root))).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING component", "STRING status",
                "STRING app.Svc", "STRING run", "METHOD " + SVC,
                "START " + WEB + " +0",
                "BEGIN 1000 http span=11 parent=0",
                "ATTR component=http",
                "ATTR3 http status=500",
                "EXCREF 1",
                "START " + SVC + " +10",
                "END +30 calls=1 flags=0x2108",
                "END +100 calls=2 flags=0x2108");
    }

    @Test
    void rawEndEventsFollowTheChildrenLikeTheAgentsExceptionOfACall() {
        Call root = web().at(0, 100)
                .rawEnd((out, symbol) -> out.exceptionRef(1))
                .child(svc().at(10, 20));

        assertThat(events(new TraceBuilder().encode(root))).containsSubsequence(
                "START " + WEB + " +0",
                "START " + SVC + " +10",
                "END +30 calls=1 flags=0x2108",
                "EXCREF 1",
                "END +100 calls=2 flags=0x2108");
    }

    @Test
    void explicitCallsOverrideTheDefault() {
        Call root = web().at(0, 100).calls(17);

        assertThat(events(new TraceBuilder().encode(root))).last().isEqualTo("END +100 calls=17 flags=0x2108");
    }

    // --- AC 5: session state, ids, determinism, validation -------------------------------------------------------

    @Test
    void secondEncodeOfKnownMethodsAndKeysHasEmptyAgd() {
        TraceBuilder builder = new TraceBuilder();
        Submission first = builder.encode(TraceBuilderFidelityTest.fixtureCall());

        Submission second = builder.encode(TraceBuilderFidelityTest.fixtureCall());

        assertThat(first.agd()).isNotEmpty();
        assertThat(second.agd()).isEmpty();
        assertThat(TraceEvents.decode(first.agd(), second.trc()))
                .endsWith(FixturesTest.FIXTURE_TRC_EVENTS);
    }

    @Test
    void resetResendsEverySymbolAndRestartsMethodIds() {
        TraceBuilder builder = new TraceBuilder();
        builder.encode(web().child(Call.of("app.Other", "x", "()V")));
        Call root = svc().begin("job", 5L).spanId(3).child(web().begin("http", 6L).spanId(4));

        builder.reset();
        Submission s = builder.encode(root);

        TraceEvents te = TraceEvents.of(s.agd());
        assertThat(te.events()).containsExactly(
                "STRING app.Svc", "STRING run", "STRING ()V", "METHOD " + SVC,
                "STRING job",
                "STRING app.Web", "STRING handle", "METHOD " + WEB,
                "STRING http");
        assertThat(te.methodIds()).containsExactly(1, 2);
    }

    @Test
    void symbolIdsStartAt100AndMethodIdsAt1() {
        TraceBuilder builder = new TraceBuilder();
        Submission a = builder.encode(web().child(svc()));
        Submission b = builder.encode(Call.of("app.New", "go", "(I)V").begin("job", 1L).attr("k", "v"));

        TraceEvents te = TraceEvents.of(a.agd(), b.agd());
        assertThat(te.symbolIds()).hasSize(11).allSatisfy(id -> assertThat(id).isGreaterThanOrEqualTo(100));
        assertThat(te.methodIds()).containsExactly(1, 2, 3);
    }

    @Test
    void symbolIdsStayStableAcrossReset() {
        TraceBuilder builder = new TraceBuilder();
        Submission before = builder.encode(web());
        builder.reset();
        Submission after = builder.encode(web());

        assertThat(after.agd()).isEqualTo(before.agd());
    }

    @Test
    void sameSeedGivesIdenticalBytes() {
        Call root = Call.of("app.Web", "handle", "()V").begin("http", 1L)
                .child(Call.of("app.Dao", "query", "()V").begin("db", 2L));

        Submission a = new TraceBuilder(42).encode(root);
        Submission b = new TraceBuilder(42).encode(root);
        Submission other = new TraceBuilder(43).encode(root);

        assertThat(a.agd()).isEqualTo(b.agd());
        assertThat(a.trc()).isEqualTo(b.trc());
        assertThat(a.traceId()).isEqualTo(b.traceId());
        assertThat(other.spanIds()).isNotEqualTo(a.spanIds());
    }

    @Test
    void defaultIdsAreDrawnPerEncode() {
        TraceBuilder builder = new TraceBuilder();
        Call root = Call.of("app.Web", "handle", "()V").begin("http", 1L)
                .child(Call.of("app.Dao", "query", "()V").begin("db", 2L));

        Submission a = builder.encode(root);
        Submission b = builder.encode(root);

        assertThat(a.traceId()).matches("[0-9a-f]{32}");
        assertThat(a.spanIds()).hasSize(2).doesNotContain(0L);
        assertThat(b.traceId()).isNotEqualTo(a.traceId());
        assertThat(b.spanIds()).doesNotContainAnyElementsOf(a.spanIds());
    }

    @Test
    void explicitTraceIdIsUsedAsGiven() {
        Submission s = new TraceBuilder().encode(web().traceId("not-hex"));

        assertThat(s.traceId()).isEqualTo("not-hex");
    }

    @Test
    void spanIdZeroIsRejected() {
        assertThatThrownBy(() -> svc().spanId(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rootWithoutBeginIsRejected() {
        assertThatThrownBy(() -> new TraceBuilder().encode(svc()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void traceIdOnNestedCallIsRejected() {
        Call root = web().child(svc().traceId("0123456789abcdef0123456789abcdef"));

        assertThatThrownBy(() -> new TraceBuilder().encode(root)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void errorWithoutBeginIsRejected() {
        Call root = web().child(svc().error());

        assertThatThrownBy(() -> new TraceBuilder().encode(root)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectedEncodeLeavesSessionStateUntouched() {
        TraceBuilder builder = new TraceBuilder();
        assertThatThrownBy(() -> builder.encode(web().child(svc().error())))
                .isInstanceOf(IllegalArgumentException.class);

        Submission s = builder.encode(web());

        assertThat(TraceEvents.decode(s.agd())).startsWith("STRING app.Web");
    }

    @Test
    void encodeFailingWhileWritingLeavesSessionStateUntouched() {
        TraceBuilder builder = new TraceBuilder();
        Call failing = web().child(svc().raw((out, symbol) -> {
            throw new IllegalStateException("boom");
        }));
        assertThatThrownBy(() -> builder.encode(failing)).isInstanceOf(IllegalStateException.class);

        Submission s = builder.encode(web().child(svc()));

        assertThat(TraceEvents.of(s.agd()).events()).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD " + WEB,
                "STRING http",
                "STRING app.Svc", "STRING run", "METHOD " + SVC);
        assertThat(TraceEvents.of(s.agd()).methodIds()).containsExactly(1, 2);
    }

    // --- Submission.entries --------------------------------------------------------------------------------------

    @Test
    void entriesCarryTheAgentHeaders() {
        Submission s = new TraceBuilder().encode(web().traceId("0123456789abcdef0123456789abcdef"));

        List<RawDumpEntry> entries = s.entries("00000000deadbeef", true);

        assertThat(entries).extracting(RawDumpEntry::uri)
                .containsExactly(AgentProtocol.SUBMIT_AGD, AgentProtocol.SUBMIT_TRC);
        RawDumpEntry agd = entries.get(0);
        assertThat(agd.body()).isEqualTo(s.agd());
        assertThat(agd.header("Content-Type")).contains("application/zorka+cbor+v1");
        assertThat(agd.header("X-Zorka-Session-ID")).contains("00000000deadbeef");
        assertThat(agd.header("X-Zorka-Session-Reset")).contains("true");
        assertThat(agd.header("X-Zorka-Trace-ID")).isEmpty();
        RawDumpEntry trc = entries.get(1);
        assertThat(trc.body()).isEqualTo(s.trc());
        assertThat(trc.header("Content-Type")).contains("application/zorka+cbor+v1");
        assertThat(trc.header("X-Zorka-Session-ID")).contains("00000000deadbeef");
        assertThat(trc.header("X-Zorka-Session-Reset")).contains("false");
        assertThat(trc.header("X-Zorka-Trace-ID")).contains("0123456789abcdef0123456789abcdef");
    }

    @Test
    void entriesOmitAnEmptyAgd() {
        TraceBuilder builder = new TraceBuilder();
        builder.encode(web());
        Submission s = builder.encode(web());

        assertThat(s.entries("00000000deadbeef", false)).extracting(RawDumpEntry::uri)
                .containsExactly(AgentProtocol.SUBMIT_TRC);
    }

    @Test
    void submissionsCompareByContentAndKeepTheirBytes() {
        Submission a = new TraceBuilder().encode(web().traceId("t1"));
        Submission b = new TraceBuilder().encode(web().traceId("t1"));

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a.toString()).doesNotContain("[B@").contains("t1");
        byte[] trc = a.trc();
        trc[0] ^= 1;
        assertThat(a.trc()).isEqualTo(b.trc());
        assertThat(new TraceBuilder().encode(web().traceId("t2"))).isNotEqualTo(a);
    }

    private static int countPairs(byte[] data, int first, int second) {
        int n = 0;
        for (int i = 0; i + 1 < data.length; i++) {
            if ((data[i] & 0xFF) == first && (data[i + 1] & 0xFF) == second) {
                n++;
            }
        }
        return n;
    }
}
