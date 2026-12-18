package com.jitlogic.zico.collector.extract;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpanTreesTest {

    private static Span span(long id, long parent, long tstamp) {
        return new Span("t", id, parent, "http", tstamp, 1, 1, 1, 0, false, "k", "m" + id, null, null, null);
    }

    private static List<Long> ids(List<SpanNode> nodes) {
        return nodes.stream().map(n -> n.span().spanId()).toList();
    }

    private static int count(List<SpanNode> nodes) {
        int n = 0;
        for (SpanNode node : nodes) {
            n += 1 + count(node.children());
        }
        return n;
    }

    @Test
    void childrenAreLinkedByParentIdAndOrderedByTimestamp() {
        List<Span> spans = List.of(
                span(1, 0, 100),   // R
                span(2, 1, 300),   // C1
                span(3, 2, 400),   // G
                span(4, 1, 200),   // C2, earlier than C1
                span(9, 77, 150)); // O, parent not in the list

        List<SpanNode> roots = SpanTrees.of(spans);

        assertThat(ids(roots)).containsExactly(1L, 9L);
        SpanNode r = roots.get(0);
        assertThat(ids(r.children())).containsExactly(4L, 2L);
        assertThat(ids(r.children().get(1).children())).containsExactly(3L);
        assertThat(roots.get(1).children()).isEmpty();
        assertThat(count(roots)).isEqualTo(5);
    }

    @Test
    void aSpanItsOwnParentIsARoot() {
        List<SpanNode> roots = SpanTrees.of(List.of(span(5, 5, 1)));

        assertThat(ids(roots)).containsExactly(5L);
        assertThat(roots.get(0).children()).isEmpty();
    }

    @Test
    void aRootSpanIsNotAttachedToASpanWithIdZero() {
        List<Span> spans = List.of(span(0, 0, 10), span(5, 0, 20), span(6, 0, 30));

        List<SpanNode> roots = SpanTrees.of(spans);

        assertThat(ids(roots)).containsExactly(0L, 5L, 6L);
        assertThat(count(roots)).isEqualTo(3);
    }

    @Test
    void aParentCycleMakesItsMembersRootsEachOnce() {
        List<Span> spans = List.of(span(1, 2, 10), span(2, 1, 20), span(3, 2, 30));

        List<SpanNode> roots = SpanTrees.of(spans);

        assertThat(ids(roots)).containsExactly(1L, 2L);
        assertThat(roots.get(0).children()).isEmpty();
        assertThat(ids(roots.get(1).children())).containsExactly(3L); // hangs off the cycle, keeps its parent
        assertThat(count(roots)).isEqualTo(3);
    }

    @Test
    void aLongerCycleWithATailIsCutOnItsMembersOnly() {
        // 4 -> 1 -> 2 -> 3 -> 1
        List<Span> spans = List.of(span(1, 3, 10), span(2, 1, 20), span(3, 2, 30), span(4, 1, 40));

        List<SpanNode> roots = SpanTrees.of(spans);

        assertThat(ids(roots)).containsExactly(1L, 2L, 3L);
        assertThat(ids(roots.get(0).children())).containsExactly(4L);
        assertThat(count(roots)).isEqualTo(4);
    }

    @Test
    void equalTimestampsAreOrderedByHexSpanIdWithNegativeIdsLast() {
        List<Span> spans = List.of(span(-1, 0, 5), span(0x20, 0, 5), span(0x03, 0, 5), span(Long.MIN_VALUE, 0, 5));

        List<Long> got = ids(SpanTrees.of(spans));

        assertThat(got).containsExactly(3L, 0x20L, Long.MIN_VALUE, -1L);
        assertThat(got.stream().map(Span::hex).toList()).isSorted();
    }

    @Test
    void duplicateSpanIdsAppearOnceEachAndChildrenAttachToTheFirst() {
        List<Span> spans = List.of(span(1, 0, 10), span(1, 0, 20), span(2, 1, 30));

        List<SpanNode> roots = SpanTrees.of(spans);

        assertThat(count(roots)).isEqualTo(3);
        assertThat(roots).hasSize(2);
        assertThat(ids(roots.get(0).children())).containsExactly(2L);
    }

    @Test
    void emptyListGivesNoRootsAndInputIsNotModified() {
        assertThat(SpanTrees.of(List.of())).isEmpty();
        List<Span> in = new ArrayList<>(List.of(span(2, 0, 20), span(1, 0, 10)));

        SpanTrees.of(in);

        assertThat(ids(SpanTrees.of(in))).containsExactly(1L, 2L);
        assertThat(in.get(0).spanId()).isEqualTo(2L);
    }
}
