package com.jitlogic.zico.collector.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MemoryStoreSearchTest {

    private static final long MIN = 60_000L;

    private MemoryStore store;
    private SearchDataSet data;

    @BeforeEach
    void load() {
        store = new MemoryStore(new MemoryStoreConfig(16L << 20));
        data = SearchDataSet.load(store);
    }

    private List<String> found(SpanQuery.Builder q) {
        return data.names(store.search(q.build()));
    }

    private static SpanQuery.Builder q() {
        return SpanQuery.builder();
    }

    private static Instant at(long minute) {
        return Instant.ofEpochMilli(SearchDataSet.T0 + minute * MIN);
    }

    @Test
    void noFiltersFindEverySpan() {
        assertThat(found(q())).containsExactlyInAnyOrderElementsOf(SearchDataSet.NAMES);
    }

    @Test
    void traceIdFindsTheSpansOfThatTraceOnly() {
        assertThat(found(q().traceId(SearchDataSet.DISTRIBUTED_TRACE_ID))).containsExactlyInAnyOrder("d1", "d2", "d3");
        assertThat(found(q().traceId(data.traceId("o05")))).containsExactly("o05");
        assertThat(found(q().traceId("ffffffffffffffffffffffffffffffff"))).isEmpty();
    }

    @Test
    void spanIdFindsThatSpan() {
        assertThat(found(q().spanId(data.spanId("o06")))).containsExactly("o06");
        assertThat(found(q().spanId(0x200L))).containsExactly("d2");
        assertThat(found(q().spanId(0x7777L))).isEmpty();
    }

    @Test
    void traceIdAndSpanIdCombine() {
        assertThat(found(q().traceId(SearchDataSet.DISTRIBUTED_TRACE_ID).spanId(0x300L))).containsExactly("d3");
        assertThat(found(q().traceId(SearchDataSet.DISTRIBUTED_TRACE_ID).spanId(data.spanId("o01")))).isEmpty();
    }

    @Test
    void rootsOnlyDropsSpansWithAParent() {
        List<String> expected = new ArrayList<>(SearchDataSet.NAMES);
        expected.removeAll(List.of("d2", "d3"));

        assertThat(found(q().rootsOnly(true))).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void errorsOnlyKeepsSpansInError() {
        assertThat(found(q().errorsOnly(true))).containsExactlyInAnyOrder("o03", "o05", "b04", "d2");
    }

    @Test
    void minDurationIsInclusive() {
        assertThat(found(q().minDurationNs(100_000_000L))).containsExactlyInAnyOrder(
                "o03", "o04", "o05", "o08", "o10", "o11", "b02", "b03", "b04", "b05", "b06", "d1", "d2");
        assertThat(found(q().minDurationNs(100_000_001L))).doesNotContain("o04");
        assertThat(found(q().minDurationNs(2_000_000_001L))).isEmpty();
    }

    @Test
    void fromIsInclusiveAndToIsExclusive() {
        assertThat(found(q().from(at(60)).to(at(90)))).containsExactlyInAnyOrder("o07", "b05", "o08", "b06");
        assertThat(found(q().from(at(90)).to(at(91)))).containsExactly("o09");
        assertThat(found(q().from(at(110)))).containsExactlyInAnyOrder("o11", "o12", "b09");
        assertThat(found(q().to(at(10)))).containsExactlyInAnyOrder("o01", "b01");
    }

    @Test
    void fromAndToRoundSubMillisecondBoundsUp() {
        // o07 is at exactly minute 60: a `from` 1 ns later excludes it, a `to` 1 ns later includes it
        assertThat(found(q().from(at(60).plusNanos(1)).to(at(61)))).isEmpty();
        assertThat(found(q().from(at(60)).to(at(60).plusNanos(1)))).containsExactly("o07");
    }

    @Test
    void textMatchesMethodIgnoringCase() {
        assertThat(found(q().text("placeorder"))).containsExactlyInAnyOrder("o01", "o03");
        assertThat(found(q().text("INVOICEREPORT"))).containsExactly("b09");
        assertThat(found(q().text("invoicereport"))).containsExactly("b09");
    }

    @Test
    void textMatchesClassDotMethod() {
        assertThat(found(q().text("OrderService.placeO"))).containsExactlyInAnyOrder("o01", "o03");
    }

    @Test
    void textMatchesAttributeKeyIgnoringCase() {
        assertThat(found(q().text("CURRENCY"))).containsExactlyInAnyOrder("b01", "b02", "b03", "b04", "b05", "b07");
        assertThat(found(q().text("reason"))).containsExactly("o05");
    }

    @Test
    void textMatchesAttributeValueIgnoringCase() {
        assertThat(found(q().text("fraud"))).containsExactly("o05");
        assertThat(found(q().text("USD"))).containsExactlyInAnyOrder("b02", "b04");
    }

    @Test
    void textDoesNotLookAtTraceTypeOrTraceIds() {
        assertThat(found(q().text("jms"))).isEmpty();
        assertThat(found(q().text("d1d1d1d1"))).isEmpty();
    }

    @Test
    void attrsRequireEveryPairToEqual() {
        assertThat(found(q().attrs(Map.of("customer", "alice", "region", "us")))).containsExactlyInAnyOrder("o04", "o09");
        assertThat(found(q().attrs(Map.of("currency", "usd")))).containsExactly("b02");
        assertThat(found(q().attrs(Map.of("customer", "alice", "region", "mars")))).isEmpty();
    }

    @Test
    void attrsNoSpanHasGiveAnEmptyResult() {
        assertThat(found(q().attrs(Map.of("no.such.key", "x")))).isEmpty();
        assertThat(found(q().attrs(Map.of("customer", "alice", "no.such.key", "x")))).isEmpty();
    }

    @Test
    void fourFiltersCombine() {
        SpanQuery.Builder b = q().errorsOnly(true).minDurationNs(500_000_000L).to(at(100))
                .attrs(Map.of("local.service", "billing"));

        assertThat(found(b)).containsExactly("b04");
        // each filter alone lets other Spans through
        assertThat(found(q().errorsOnly(true))).hasSize(4);
        assertThat(found(q().minDurationNs(500_000_000L))).hasSizeGreaterThan(1);
        assertThat(found(q().to(at(100)))).hasSizeGreaterThan(1);
        assertThat(found(q().attrs(Map.of("local.service", "billing")))).hasSizeGreaterThan(1);
    }

    @Test
    void searchPageHasNoPayloadUnlessAsked() {
        SpanPage page = store.search(q().traceId(data.traceId("o01")).build());

        assertThat(page.spans()).hasSize(1);
        assertThat(page.spans().get(0).payload()).isNull();
    }
}
