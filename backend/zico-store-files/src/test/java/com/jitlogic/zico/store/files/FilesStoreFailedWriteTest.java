package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RecordingStore;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

/** A trace whose write fails part-way leaves no Span, and is stored once when the agent sends it again. */
class FilesStoreFailedWriteTest {

    private static final long MB = 1024 * 1024;
    private static final String SESSION = "0a";
    private static final SpanQuery ALL = SpanQuery.builder().limit(100).build();

    @TempDir
    Path dir;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(FilesStore.class);

    /** A three-Span trace and its Spans, in arrival order. */
    private final Submission trace = new TraceBuilder().encode(Call.of("a.Svc", "outer", "()V").begin("http", 2L).spanId(1)
            .child(Call.of("a.Dao", "in1", "()V").begin("sql", 2L).spanId(2).flags(0x0108))
            .child(Call.of("a.Dao", "in2", "()V").begin("sql", 2L).spanId(3).flags(0x0108)));
    private final List<Span> traceSpans = spansOf(trace);
    private final Span earlierSpan = TestSpans.spans(1).get(0);

    /** Free bytes of the simulated disk. */
    private long free = Long.MAX_VALUE;
    /** Whether the disk has room again once a write has failed. */
    private boolean freedAfterFailure;
    /** Segment files opened and not closed. */
    private int openFiles;
    /** Run when a write does not fit, before it fails with {@code IOException}. */
    private Runnable onFull = () -> {
    };

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    // With room again, closing a gzip segment still writes what it holds: that must be cut off too.
    @ParameterizedTest(name = "{0}, earlier Span: {1}, room again on close: {2}")
    @CsvSource({"NONE, false, false", "NONE, true, false", "NONE, false, true", "NONE, true, true",
            "GZIP, false, false", "GZIP, true, false", "GZIP, false, true", "GZIP, true, true"})
    void aTraceWhoseSecondSpanFailsLeavesNoSpanAndItsResendIsStoredOnce(Compression compress, boolean earlier,
            boolean freed) throws Exception {
        long room = roomForOneAndAHalfSpans(compress, earlier);
        Path store = Files.createDirectory(dir.resolve("store"));
        List<Span> before = earlier ? List.of(earlierSpan) : List.of();
        List<Span> after = new ArrayList<>(traceSpans.reversed()); // newest first
        after.addAll(before);

        try (FilesStore s = open(store, compress)) {
            before.forEach(s::add);
            long length = bytesIn(store);
            AgentSessions sessions = sessions(s);
            free = room - length;
            freedAfterFailure = freed;

            assertThatThrownBy(() -> sessions.submitTrc(SESSION, trace.traceId(), trace.trc()))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasRootCauseMessage("No space left on device");

            assertThat(s.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactlyElementsOf(before.stream().map(Span::spanId).toList());
            assertThat(s.spanCounts(List.of(trace.traceId()))).isEmpty();
            assertThat(s.status().spanCount()).isEqualTo(before.size());
            // Nothing of the trace is on disk.
            assertThat(bytesIn(store)).isEqualTo(length);

            free = Long.MAX_VALUE;
            assertThat(sessions.submitTrc(SESSION, trace.traceId(), trace.trc())).isEqualTo(IngestResult.accepted(3));
            assertThat(s.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactlyElementsOf(after.stream().map(Span::spanId).toList());
        }
        try (FilesStore ro = FilesStore.readOnly(store)) {
            assertThat(ro.search(ALL).spans()).extracting(Span::spanId)
                    .containsExactlyElementsOf(after.stream().map(Span::spanId).toList());
        }
        assertThat(warnings()).isEmpty();
    }

    // Agents resend while the disk stays full: each failure used to leave one more segment, and gzip an open file.
    @ParameterizedTest(name = "{0}, {1} bytes free")
    @CsvSource({"NONE, 0", "NONE, 100", "GZIP, 0", "GZIP, 5", "GZIP, 10", "GZIP, 100"})
    void writesThatKeepFailingLeaveNoSegmentAndNoOpenFile(Compression compress, long room) throws Exception {
        try (FilesStore s = open(dir, compress)) {
            for (int i = 0; i < 5; i++) {
                free = room;
                assertThatThrownBy(() -> s.addAll(traceSpans)).isInstanceOf(UncheckedIOException.class)
                        .hasRootCauseMessage("No space left on device");
            }
            assertThat(openFiles).isZero();
            assertThat(segmentsIn(dir)).isZero();
            assertThat(s.status().spanCount()).isZero();

            free = Long.MAX_VALUE;
            s.addAll(traceSpans);
            assertThat(segmentsIn(dir)).isEqualTo(1);
            assertThat(s.search(ALL).spans()).hasSize(3);
        }
        assertThat(openFiles).isZero();
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aTraceWithASpanThatCannotBeWrittenAsALineStoresNothing() throws Exception {
        try (FilesStore s = open(dir, Compression.NONE)) {
            assertThatThrownBy(() -> s.addAll(Arrays.asList(traceSpans.get(0), null)))
                    .isInstanceOf(NullPointerException.class);
            assertThat(s.search(ALL).spans()).isEmpty();
            assertThat(bytesIn(dir)).isZero();
        }
    }

    @Test
    void aWriteFailingWithAnErrorIsCutBackToo() throws Exception {
        try (FilesStore s = open(dir, Compression.NONE)) {
            free = 10;
            freedAfterFailure = true;
            onFull = () -> {
                throw new OutOfMemoryError("Direct buffer memory");
            };

            assertThatThrownBy(() -> s.addAll(traceSpans)).isInstanceOf(OutOfMemoryError.class);
            assertThat(bytesIn(dir)).isZero();
        }
    }

    @Test
    void aSegmentThatCannotBeCutBackIsReportedAndTheWriteStillFails() throws Exception {
        try (FilesStore s = open(dir, Compression.NONE)) {
            free = 10;
            onFull = () -> replaceSegmentWithADirectory(dir);

            assertThatThrownBy(() -> s.addAll(traceSpans))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasRootCauseMessage("No space left on device")
                    .satisfies(e -> assertThat(e.getCause().getSuppressed()).hasSize(1));
        }
        assertThat(warnings()).singleElement().asString().startsWith("cannot cut segment ").contains(" back to 0 bytes");
    }

    // Otherwise a full disk never clears: no write succeeds, so nothing else would run retention before a restart.
    @Test
    void retentionRunsAfterAFailedWriteToo() throws Exception {
        FilesStoreConfig config = new FilesStoreConfig(dir, MB, Compression.NONE, 1024 * MB, Duration.ofDays(1));
        try (FilesStore s = FilesStore.open(config, Clock.systemUTC(), Disk::new)) {
            s.add(earlierSpan);
            s.rotate();
            try (Stream<Path> files = Files.list(dir)) {
                Files.setLastModifiedTime(files.findFirst().orElseThrow(),
                        FileTime.from(Clock.systemUTC().instant().minus(Duration.ofDays(2))));
            }
            free = 0;

            assertThatThrownBy(() -> s.addAll(traceSpans)).isInstanceOf(UncheckedIOException.class);
            assertThat(s.search(ALL).spans()).isEmpty();
            assertThat(s.status().spanCount()).isZero();
        }
    }

    private static void replaceSegmentWithADirectory(Path store) {
        try (Stream<Path> files = Files.list(store)) {
            Path segment = files.findFirst().orElseThrow();
            Files.delete(segment);
            Files.createDirectory(segment);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private FilesStore open(Path store, Compression compress) {
        return FilesStore.open(new FilesStoreConfig(store, MB, compress, 1024 * MB, null), Clock.systemUTC(), Disk::new);
    }

    /**
     * On-disk bytes of a segment with room for the first Span of the trace and half of the second. Measured on a
     * segment of its own that holds the same Spans before them: gzip packs a Span much smaller after a similar one.
     */
    private long roomForOneAndAHalfSpans(Compression compress, boolean earlier) throws IOException {
        Path probe = Files.createDirectory(dir.resolve("probe"));
        try (FilesStore s = open(probe, compress)) {
            if (earlier) {
                s.add(earlierSpan);
            }
            s.add(traceSpans.get(0));
            long one = bytesIn(probe);
            s.add(traceSpans.get(1));
            return one + (bytesIn(probe) - one) / 2;
        }
    }

    private AgentSessions sessions(FilesStore store) {
        AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                Clock.systemUTC());
        sessions.submitAgd(SESSION, true, trace.agd());
        return sessions;
    }

    private static List<Span> spansOf(Submission trace) {
        RecordingStore store = new RecordingStore();
        AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                Clock.systemUTC());
        sessions.submitAgd(SESSION, true, trace.agd());
        assertThat(sessions.submitTrc(SESSION, trace.traceId(), trace.trc())).isEqualTo(IngestResult.accepted(3));
        return store.spans();
    }

    private static long bytesIn(Path store) throws IOException {
        try (Stream<Path> files = Files.list(store)) {
            return files.mapToLong(p -> p.toFile().length()).sum();
        }
    }

    private static long segmentsIn(Path store) {
        return Segments.list(store).size();
    }

    private List<String> warnings() {
        return logs.list.stream().filter(e -> e.getLevel() == Level.WARN).map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    /** The file stream of a segment on the simulated disk: what does not fit any more is not written. */
    private class Disk extends FilterOutputStream {

        private boolean closed;

        Disk(OutputStream out) {
            super(out);
            openFiles++;
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                openFiles--;
            }
            super.close();
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            int n = (int) Math.min(len, free);
            out.write(b, off, n);
            free -= n;
            if (n < len) {
                if (freedAfterFailure) {
                    free = Long.MAX_VALUE;
                }
                onFull.run();
                throw new IOException("No space left on device");
            }
        }
    }
}
