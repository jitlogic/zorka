package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilesStoreRetentionTest {

    private static final long KB = 1024;

    @TempDir
    Path dir;

    @Test
    void beyondMaxSizeTheOldestSegmentsAreDeletedAndTheCurrentOneKept() throws Exception {
        TestClock clock = new TestClock(Instant.now());
        TreeSet<String> created = new TreeSet<>();
        long written = 0;
        try (FilesStore store = FilesStore.open(
                new FilesStoreConfig(dir, 4 * KB, Compression.NONE, 12 * KB, null), clock)) {
            List<Span> spans = TestSpans.spans(20);
            int i = 0;
            String last = null;
            while (written < 40 * KB) {
                Span s = spans.get(i++ % spans.size());
                store.add(s);
                written += SpanJson.write(SpanJson.spanNode(s, true)).length() + 1;
                created.addAll(names());
                last = names().get(names().size() - 1);
            }

            List<String> left = names();
            assertThat(totalBytes()).isLessThanOrEqualTo(12 * KB + 4 * KB);
            assertThat(left).contains(last);
            assertThat(left.size()).isLessThan(created.size());
            List<String> newest = new ArrayList<>(created).subList(created.size() - left.size(), created.size());
            assertThat(left).as("the deleted segments are the oldest").containsExactlyElementsOf(newest);
        }
    }

    @Test
    void segmentsOlderThanMaxAgeAreDeletedAtTheNextRetentionRun() throws Exception {
        Instant now = Instant.now();
        TestClock clock = new TestClock(now);
        List<Span> spans = TestSpans.spans(4);
        try (FilesStore store = FilesStore.open(
                new FilesStoreConfig(dir, 1024 * KB, Compression.NONE, 1024 * KB, Duration.ofHours(1)), clock)) {
            store.add(spans.get(0));
            store.rotate();
            store.add(spans.get(1));
            store.rotate();
            store.add(spans.get(2));
            List<String> names = names();
            assertThat(names).hasSize(3);
            Files.setLastModifiedTime(dir.resolve(names.get(0)), FileTime.from(now.minus(Duration.ofHours(2))));
            Files.setLastModifiedTime(dir.resolve(names.get(1)), FileTime.from(now.minus(Duration.ofMinutes(30))));

            clock.advance(Duration.ofSeconds(61));
            store.add(spans.get(3));

            assertThat(names()).containsExactly(names.get(1), names.get(2));
        }
    }

    private List<String> names() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString())
                    .sorted(java.util.Comparator.comparingInt(FilesStoreSegmentsTest::seq)).toList();
        }
    }

    private long totalBytes() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.mapToLong(p -> p.toFile().length()).sum();
        }
    }
}
