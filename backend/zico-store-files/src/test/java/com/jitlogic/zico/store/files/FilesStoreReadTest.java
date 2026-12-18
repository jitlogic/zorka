package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.extract.CallTrees;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Files-only read behaviour the Store contract test does not cover: paging across segments, payload, status. */
class FilesStoreReadTest {

    private static final long KB = 1024;

    @TempDir
    Path dir;

    private final TestClock clock = new TestClock(Instant.parse("2026-03-04T05:06:07Z"));

    @Test
    void pagesCrossSegmentBoundariesAndMoreIsExact() throws Exception {
        List<Span> spans = TestSpans.spans(12);
        try (FilesStore store = FilesStore.open(config(2 * KB, 1024 * KB), clock)) {
            spans.forEach(store::add);
            assertThat(segmentCount()).isGreaterThanOrEqualTo(3);

            SpanPage p1 = store.search(SpanQuery.builder().limit(5).offset(0).build());
            SpanPage p2 = store.search(SpanQuery.builder().limit(5).offset(5).build());
            SpanPage p3 = store.search(SpanQuery.builder().limit(2).offset(10).build());
            SpanPage p4 = store.search(SpanQuery.builder().limit(2).offset(12).build());

            assertThat(p1.spans()).extracting(Span::method).containsExactly("m11", "m10", "m9", "m8", "m7");
            assertThat(p1.more()).isTrue();
            assertThat(p2.spans()).extracting(Span::method).containsExactly("m6", "m5", "m4", "m3", "m2");
            assertThat(p2.more()).isTrue();
            assertThat(p3.spans()).extracting(Span::method).containsExactly("m1", "m0");
            assertThat(p3.more()).isFalse();
            assertThat(p4.spans()).isEmpty();
            assertThat(p4.more()).isFalse();
        }
    }

    @Test
    void anOffsetNearIntegerMaxValueGivesAnEmptyPage() {
        try (FilesStore store = FilesStore.open(config(2 * KB, 1024 * KB), clock)) {
            TestSpans.spans(12).forEach(store::add);

            SpanPage p = store.search(SpanQuery.builder().limit(50).offset(Integer.MAX_VALUE - 5).build());
            assertThat(p.spans()).isEmpty();
            assertThat(p.more()).isFalse();
            SpanPage last = store.search(SpanQuery.builder().limit(SpanQuery.MAX_LIMIT).offset(11).build());
            assertThat(last.spans()).extracting(Span::method).containsExactly("m0");
            assertThat(last.more()).isFalse();
        }
    }

    @Test
    void searchCarriesThePayloadOnlyWhenAskedAndGetAlways() {
        Span span = TestSpans.spans(1).get(0);
        try (FilesStore store = FilesStore.open(config(1024 * KB, 1024 * KB), clock)) {
            store.add(span);

            assertThat(store.search(SpanQuery.builder().build()).spans().get(0).payload()).isNull();
            Span withPayload = store.search(SpanQuery.builder().withPayload(true).build()).spans().get(0);
            assertThat(CallTrees.of(withPayload)).isEqualTo(CallTrees.of(span));
            assertThat(CallTrees.of(store.get(span.traceId().toUpperCase(), span.spanId()).orElseThrow()))
                    .isEqualTo(CallTrees.of(span));
        }
    }

    @Test
    void statusCountsSpansAndOnDiskBytesAcrossReopenAndRetention() throws Exception {
        List<Span> spans = TestSpans.spans(10);
        try (FilesStore store = FilesStore.open(config(2 * KB, 1024 * KB), clock)) {
            spans.forEach(store::add);
            StoreStatus s = store.status();
            assertThat(s.type()).isEqualTo("files");
            assertThat(s.available()).isTrue();
            assertThat(s.spanCount()).isEqualTo(10);
            assertThat(s.usedBytes()).isEqualTo(segmentBytes());
            assertThat(s.maxBytes()).isEqualTo(1024 * KB);
            assertThat(s.message()).isNull();
        }
        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThat(ro.status().spanCount()).isEqualTo(10);
            assertThat(ro.status().maxBytes()).isEqualTo(-1);
        }
        try (FilesStore store = FilesStore.open(config(2 * KB, 4 * KB), clock)) {
            long left = store.search(SpanQuery.builder().limit(100).build()).spans().size();
            assertThat(left).isLessThan(10);
            assertThat(store.status().spanCount()).isEqualTo(left);
            assertThat(store.status().usedBytes()).isEqualTo(segmentBytes()).isLessThanOrEqualTo(4 * KB);
        }
    }

    @Test
    void statusIsUnavailableWhenTheDirectoryIsGone() throws Exception {
        Path sub = Files.createDirectory(dir.resolve("sub"));
        try (FilesStore ro = FilesStore.readOnly(sub)) {
            Files.delete(sub);
            StoreStatus s = ro.status();
            assertThat(s.available()).isFalse();
            assertThat(s.message()).contains("not readable");
        }
    }

    private FilesStoreConfig config(long segmentSize, long maxSize) {
        return new FilesStoreConfig(dir, segmentSize, Compression.NONE, maxSize, null);
    }

    private long segmentCount() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.count();
        }
    }

    private long segmentBytes() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.mapToLong(p -> p.toFile().length()).sum();
        }
    }
}
