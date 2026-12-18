package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class FilesStoreTolerantReadTest {

    private static final long MB = 1024 * 1024;
    private static final SpanQuery ALL = SpanQuery.builder().limit(100).build();

    @TempDir
    Path dir;

    private final TestClock clock = new TestClock(Instant.parse("2026-03-04T05:06:07Z"));
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(FilesStore.class);

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    @Test
    void aSegmentEndingInHalfALineIsSearchable() throws Exception {
        List<Span> spans = write(Compression.NONE, 3);
        Path seg = onlySegment();
        String half = SpanJson.write(SpanJson.spanNode(TestSpans.traces1(), true));
        Files.writeString(seg, half.substring(0, half.length() / 2), StandardOpenOption.APPEND);

        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThat(ro.search(ALL).spans()).extracting(Span::spanId).containsExactly(
                    spans.get(2).spanId(), spans.get(1).spanId(), spans.get(0).spanId());
        }
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aGzipSegmentWithoutItsTrailerIsSearchableWhileStillOpen() {
        List<Span> spans = TestSpans.spans(3);
        try (FilesStore store = FilesStore.open(config(Compression.GZIP), clock)) {
            spans.forEach(store::add);
            assertThat(onlySegmentName()).endsWith(".jsonl.gz");

            try (FilesStore ro = FilesStore.readOnly(dir)) {
                assertThat(ro.search(ALL).spans()).extracting(Span::spanId).containsExactly(
                        spans.get(2).spanId(), spans.get(1).spanId(), spans.get(0).spanId());
            }
            assertThat(store.search(ALL).spans()).hasSize(3);
        }
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aDamagedGzipSegmentEndsWithOneWarn() throws Exception {
        List<Span> spans = write(Compression.GZIP, 3);
        Path seg = onlySegment();
        byte[] gz = Files.readAllBytes(seg);
        gz[gz.length - 8] ^= 0x55; // CRC32 of the trailer
        Files.write(seg, gz);

        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThat(ro.search(ALL).spans()).extracting(Span::spanId).containsExactly(
                    spans.get(2).spanId(), spans.get(1).spanId(), spans.get(0).spanId());
            assertThat(ro.search(ALL).spans()).hasSize(3);
        }
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage()).contains(onlySegmentName());
    }

    @Test
    void aGzipSegmentWithAnInvalidHeaderGivesOneWarn() throws Exception {
        Files.writeString(dir.resolve(Segments.name(Instant.parse("2026-03-04T05:06:07Z"), 1, Compression.GZIP)),
                "not gzip at all\n");

        try (FilesStore ro = FilesStore.readOnly(dir)) {
            assertThat(ro.search(ALL).spans()).isEmpty();
            assertThat(ro.search(ALL).spans()).isEmpty();
        }
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void anUnparsableLineInTheMiddleIsSkippedWithOneWarnForTheSegment() throws Exception {
        List<Span> spans = TestSpans.spans(2);
        try (FilesStore store = FilesStore.open(config(Compression.NONE), clock)) {
            store.add(spans.get(0));
            appendRaw("{\"v\":1,\"traceId\": garbage\n");
            store.add(spans.get(1));

            assertThat(store.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactly(spans.get(1).spanId(), spans.get(0).spanId());
            assertThat(store.search(ALL).spans()).hasSize(2);
        }
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage()).contains(onlySegmentName());
    }

    @Test
    void aSearchWithoutPayloadDoesNotParseTheTree() throws Exception {
        try (FilesStore store = FilesStore.open(config(Compression.NONE), clock)) {
            store.add(TestSpans.spans(1).get(0));
            String line = SpanJson.write(SpanJson.spanNode(TestSpans.traces1(), false)
                    .put("tree", "placeholder")).replace("\"tree\":\"placeholder\"", "\"tree\":{\"x\":1}");
            appendRaw(line + "\n");

            assertThat(store.search(ALL).spans()).extracting(Span::traceId)
                    .first().isEqualTo("e510919ee436643e6ff5f80e5f8357a2");
        }
        assertThat(warnings()).isEmpty();
    }

    private List<Span> write(Compression c, int n) {
        List<Span> spans = TestSpans.spans(n);
        try (FilesStore store = FilesStore.open(config(c), clock)) {
            spans.forEach(store::add);
        }
        return spans;
    }

    private void appendRaw(String text) throws IOException {
        try (OutputStream out = Files.newOutputStream(onlySegment(), StandardOpenOption.APPEND)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private List<ILoggingEvent> warnings() {
        return logs.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    }

    private FilesStoreConfig config(Compression c) {
        return new FilesStoreConfig(dir, MB, c, 100 * MB, null);
    }

    private String onlySegmentName() {
        return onlySegment().getFileName().toString();
    }

    private Path onlySegment() {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> all = s.toList();
            assertThat(all).hasSize(1);
            return all.get(0);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
