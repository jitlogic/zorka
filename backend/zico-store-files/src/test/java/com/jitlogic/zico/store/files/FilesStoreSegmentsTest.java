package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilesStoreSegmentsTest {

    static final long KB = 1024;
    static final Pattern NAME = Pattern.compile("spans-\\d{8}-\\d{6}-(\\d{6})\\.jsonl");
    static final SpanQuery ALL = SpanQuery.builder().limit(SpanQuery.MAX_LIMIT).build();

    @TempDir
    Path dir;

    private final TestClock clock = new TestClock(Instant.parse("2026-03-04T05:06:07Z"));

    @Test
    void segmentsRotateBySizeAndASearchReturnsAllSpansInReverseAddOrder() throws Exception {
        List<Span> spans = TestSpans.contractDataSet();
        List<Span> added = new ArrayList<>(spans);
        added.addAll(spans);

        try (FilesStore store = FilesStore.open(config(4 * KB), clock)) {
            added.forEach(store::add);

            List<String> names = segmentNames();
            assertThat(names).hasSizeGreaterThanOrEqualTo(3).allMatch(n -> NAME.matcher(n).matches());
            assertThat(names.get(0)).startsWith("spans-20260304-050607-");
            List<Integer> seqs = names.stream().map(FilesStoreSegmentsTest::seq).toList();
            assertThat(seqs).isSorted().doesNotHaveDuplicates();

            List<Span> expected = new ArrayList<>(added.stream().map(s -> s.withPayload(null)).toList());
            Collections.reverse(expected);
            assertThat(store.search(ALL).spans()).containsExactlyElementsOf(expected);
        }
    }

    @Test
    void openCreatesNoSegmentAndReopeningAddsANewSegmentWithTheNextSeq() throws Exception {
        List<Span> spans = TestSpans.spans(3);
        try (FilesStore store = FilesStore.open(config(1024 * KB), clock)) {
            assertThat(segmentNames()).isEmpty();
            store.add(spans.get(0));
            store.add(spans.get(1));
        }
        assertThat(segmentNames()).hasSize(1);
        int first = seq(segmentNames().get(0));

        try (FilesStore store = FilesStore.open(config(1024 * KB), clock)) {
            assertThat(segmentNames()).hasSize(1);
            store.add(spans.get(2));
            assertThat(store.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactly(spans.get(2).spanId(), spans.get(1).spanId(), spans.get(0).spanId());
        }
        assertThat(segmentNames()).hasSize(2);
        assertThat(seq(segmentNames().get(1))).isEqualTo(first + 1);
    }

    @Test
    void rotateMakesTheNextAddStartANewSegment() throws Exception {
        List<Span> spans = TestSpans.spans(3);
        try (FilesStore store = FilesStore.open(config(1024 * KB), clock)) {
            store.add(spans.get(0));
            store.add(spans.get(1));
            store.rotate();
            assertThat(segmentNames()).hasSize(1);
            store.add(spans.get(2));
            assertThat(segmentNames()).hasSize(2);
            assertThat(lines(segmentNames().get(1))).hasSize(1);
        }
    }

    @Test
    void readOnlyRejectsAddAndRotateAndReadsWhatWasWritten() throws Exception {
        List<Span> spans = TestSpans.spans(2);
        try (FilesStore store = FilesStore.open(config(1024 * KB), clock)) {
            spans.forEach(store::add);
        }
        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThatThrownBy(() -> ro.add(spans.get(0))).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(ro::rotate).isInstanceOf(UnsupportedOperationException.class);
            assertThat(ro.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactly(spans.get(1).spanId(), spans.get(0).spanId());
        }
        assertThat(segmentNames()).hasSize(1);
    }

    @Test
    void aRetentionFailureAfterTheLineIsWrittenDoesNotFailTheAdd() throws Exception {
        Path sub = Files.createDirectory(dir.resolve("sub"));
        List<Span> spans = TestSpans.spans(2);
        try (FilesStore store = FilesStore.open(new FilesStoreConfig(sub, 1024 * KB, Compression.NONE, 1024 * KB,
                null), clock)) {
            store.add(spans.get(0));
            try (Stream<Path> s = Files.list(sub)) {
                for (Path p : s.toList()) {
                    Files.delete(p); // the open segment stays writable on POSIX
                }
            }
            Files.delete(sub); // retention cannot list the directory any more
            clock.advance(Duration.ofMinutes(2));

            store.add(spans.get(1)); // written to the open segment; then retention fails and is only logged
        }
    }

    @Test
    void readOnlyOnAMissingDirectoryThrows() {
        assertThatThrownBy(() -> FilesStore.readOnly(dir.resolve("missing")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readOnlyOnAnEmptyDirectoryGivesEmptySearches() {
        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThat(ro.search(ALL).spans()).isEmpty();
            assertThat(ro.search(ALL).more()).isFalse();
        }
    }

    @Test
    void openFailsWhenMaxSizeIsBelowSegmentSize() {
        assertThatThrownBy(() -> new FilesStoreConfig(dir, 8 * KB, Compression.NONE, 4 * KB, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void filesNotNamedAsSegmentsAreIgnored() throws Exception {
        Files.writeString(dir.resolve("notes.txt"), "hello\n");
        Files.writeString(dir.resolve("spans-x.jsonl"), "{}\n");
        try (FilesStore store = FilesStore.open(config(1024 * KB), clock)) {
            assertThat(store.search(ALL).spans()).isEmpty();
            store.add(TestSpans.spans(1).get(0));
            assertThat(seq(segmentNames().get(0))).isEqualTo(1);
        }
    }

    private FilesStoreConfig config(long segmentSize) {
        return new FilesStoreConfig(dir, segmentSize, Compression.NONE, 1024 * 1024 * KB, null);
    }

    private List<String> segmentNames() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("spans-2"))
                    .sorted(java.util.Comparator.comparingInt(FilesStoreSegmentsTest::seq)).toList();
        }
    }

    private List<String> lines(String name) throws IOException {
        return Files.readAllLines(dir.resolve(name));
    }

    static int seq(String name) {
        Matcher m = Pattern.compile("-(\\d{6,})\\.jsonl").matcher(name);
        if (!m.find()) {
            throw new IllegalArgumentException(name);
        }
        return Integer.parseInt(m.group(1));
    }
}
