package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.DecodedPayload;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/** Call Trees far deeper than Jackson's default nesting limit (500) and the Java stack allow recursively. */
class FilesStoreDeepTreeTest {

    private static final int DEPTH = 20_000;
    private static final long MB = 1024 * 1024;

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
    void aDeepTreeIsStoredSearchedAndReadBack() {
        MethodCall tree = deepTree(DEPTH);
        Span span = TestSpans.spans(1).get(0).withPayload(new DecodedPayload(tree));

        try (FilesStore store = FilesStore.open(new FilesStoreConfig(dir, 64 * MB, Compression.NONE, 1024 * MB,
                null), clock)) {
            store.add(span);

            List<Span> meta = store.search(SpanQuery.builder().build()).spans();
            assertThat(meta).extracting(Span::spanId).containsExactly(span.spanId());
            List<Span> full = store.search(SpanQuery.builder().withPayload(true).build()).spans();
            assertThat(full).hasSize(1);
            assertSameChain(CallTrees.of(full.get(0)), tree);
            assertSameChain(CallTrees.of(store.get(span.traceId(), span.spanId()).orElseThrow()), tree);
        }
        assertThat(logs.list).noneMatch(e -> e.getLevel() == Level.WARN);
    }

    /** A chain {@code DEPTH} levels deep; each level has an attribute, the deepest an error. */
    private static MethodCall deepTree(int depth) {
        MethodCall c = new MethodCall("com.example.C.m" + (depth - 1) + "()", 10, depth - 1, true,
                Map.of("k", "v" + (depth - 1)), null, List.of());
        for (int i = depth - 2; i >= 0; i--) {
            c = new MethodCall("com.example.C.m" + i + "()", 10 + depth - i, i, false, Map.of("k", "v" + i), null,
                    List.of(c));
        }
        return c;
    }

    /** Compares level by level; record equals would recurse {@code DEPTH} times. */
    private static void assertSameChain(MethodCall actual, MethodCall expected) {
        int n = 0;
        while (expected != null) {
            assertThat(actual).isNotNull();
            assertThat(actual.method()).isEqualTo(expected.method());
            assertThat(actual.durationNs()).isEqualTo(expected.durationNs());
            assertThat(actual.offsetNs()).isEqualTo(expected.offsetNs());
            assertThat(actual.error()).isEqualTo(expected.error());
            assertThat(actual.attrs()).isEqualTo(expected.attrs());
            assertThat(actual.children()).hasSameSizeAs(expected.children());
            expected = expected.children().isEmpty() ? null : expected.children().get(0);
            actual = actual.children().isEmpty() ? null : actual.children().get(0);
            n++;
        }
        assertThat(n).isEqualTo(DEPTH);
    }
}
