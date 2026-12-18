package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RawDumpTest {

    @TempDir
    Path dir;

    @Test
    void writtenFixtureReadsBackEqual() throws Exception {
        Path file = dir.resolve("sub/dump.jsonl");
        try (RawDumpWriter writer = new RawDumpWriter(file)) {
            for (RawDumpEntry e : Fixtures.traces1()) {
                writer.write(e);
            }
        }

        assertThat(RawDumpReader.read(file)).isEqualTo(Fixtures.traces1());
    }

    @Test
    void writesOneLinePerEntryWithFieldsInOrder() throws Exception {
        Path file = dir.resolve("dump.jsonl");
        try (RawDumpWriter writer = new RawDumpWriter(file)) {
            for (RawDumpEntry e : Fixtures.traces1()) {
                writer.write(e);
            }
        }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertThat(lines).hasSize(2);
        assertThat(lines).allSatisfy(line -> {
            assertThat(line).startsWith("{\"uri\":");
            assertThat(line.indexOf("\"uri\"")).isLessThan(line.indexOf("\"headers\""));
            assertThat(line.indexOf("\"headers\"")).isLessThan(line.indexOf("\"body\""));
        });
        assertThat(lines.get(0)).contains("\"X-Zorka-Session-Reset\":[\"true\"]");
    }

    @Test
    void writerAppendsToAnExistingFile() throws Exception {
        Path file = dir.resolve("dump.jsonl");
        RawDumpEntry entry = entry("/agent/submit/agd", new byte[] {1, 2, 3});
        try (RawDumpWriter writer = new RawDumpWriter(file)) {
            writer.write(entry);
        }
        try (RawDumpWriter writer = new RawDumpWriter(file)) {
            writer.write(entry);
        }

        assertThat(RawDumpReader.read(file)).containsExactly(entry, entry);
    }

    @Test
    void badLineIsReportedWithItsNumber() throws Exception {
        Path file = dir.resolve("dump.jsonl");
        List<String> lines = new ArrayList<>(Files.readAllLines(fixtureFile()));
        lines.add("{\"uri\": \"/agent/submit/trc\", \"headers\": ");
        Files.write(file, lines);

        assertThatThrownBy(() -> RawDumpReader.read(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("line 3");
    }

    @Test
    void lineWithoutBodyIsRejected() {
        String text = "{\"uri\":\"/agent/submit/trc\",\"headers\":{}}\n";

        assertThatThrownBy(() -> RawDumpReader.read(stream(text)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("line 1");
    }

    @Test
    void readerSkipsBlankLinesAndAcceptsEscapedSlashesAndUnknownFields() throws Exception {
        String text = "\n"
                + "{\"uri\":\"\\/agent\\/submit\\/agd\",\"extra\":42,"
                + "\"headers\":{\"X-A\":[\"1\",\"2\"]},\"body\":\"AQID\"}\n"
                + "   \n";

        List<RawDumpEntry> entries = RawDumpReader.read(stream(text));

        assertThat(entries).containsExactly(new RawDumpEntry(
                "/agent/submit/agd", Map.of("X-A", List.of("1", "2")), new byte[] {1, 2, 3}));
    }

    @Test
    void entryLooksUpHeadersCaseInsensitively() {
        RawDumpEntry entry = Fixtures.traces1().get(0);

        assertThat(entry.header("x-zorka-session-id")).contains("28db0db67003c823");
        assertThat(entry.header("Content-Type")).contains("application/zorka+cbor+v1");
        assertThat(entry.header("X-Zorka-Trace-ID")).isEmpty();
    }

    @Test
    void concurrentWritersProduceWholeLines() throws Exception {
        Path file = dir.resolve("dump.jsonl");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try (RawDumpWriter writer = new RawDumpWriter(file)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 250; i++) {
                        writer.write(entry("/agent/submit/trc", new byte[1000 + thread * 250 + i]));
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(Files.readAllLines(file)).hasSize(1000);
        assertThat(RawDumpReader.read(file))
                .hasSize(1000)
                .extracting(e -> e.body().length)
                .doesNotHaveDuplicates();
    }

    private static RawDumpEntry entry(String uri, byte[] body) {
        return new RawDumpEntry(uri, Map.of(AgentProtocol.SESSION_ID, List.of("0123456789abcdef")), body);
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Path fixtureFile() throws Exception {
        return Path.of(Fixtures.class.getResource("traces1.txt").toURI());
    }
}
