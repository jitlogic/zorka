package com.jitlogic.zico.app.agent;

import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.RawDumpReader;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The Raw Dump lines appended by one test: everything after the line count taken before it. */
final class DumpTail {

    private final Path file;
    private final int mark;

    private DumpTail(Path file, int mark) {
        this.file = file;
        this.mark = mark;
    }

    static DumpTail of(Path file) throws Exception {
        return new DumpTail(file, lines(file).size());
    }

    List<RawDumpEntry> appended() throws Exception {
        List<String> lines = lines(file);
        String tail = String.join("\n", lines.subList(mark, lines.size()));
        return RawDumpReader.read(new ByteArrayInputStream(tail.getBytes(StandardCharsets.UTF_8)));
    }

    private static List<String> lines(Path file) throws Exception {
        return Files.exists(file) ? Files.readAllLines(file, StandardCharsets.UTF_8) : List.of();
    }
}
