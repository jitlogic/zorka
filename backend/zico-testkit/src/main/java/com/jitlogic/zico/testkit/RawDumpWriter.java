package com.jitlogic.zico.testkit;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Appends Raw Dump lines to a file; safe for concurrent writers, flushes every line. */
public final class RawDumpWriter implements Closeable {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final OutputStream out;

    /** Opens {@code file} for appending, creating it and its parent directories when missing. */
    public RawDumpWriter(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        this.out = Files.newOutputStream(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                StandardOpenOption.WRITE);
    }

    public synchronized void write(RawDumpEntry entry) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("uri", entry.uri());
        ObjectNode headers = node.putObject("headers");
        for (Map.Entry<String, List<String>> h : entry.headers().entrySet()) {
            ArrayNode values = headers.putArray(h.getKey());
            h.getValue().forEach(values::add);
        }
        node.put("body", Base64.getEncoder().encodeToString(entry.body()));
        byte[] line = MAPPER.writeValueAsBytes(node);
        try {
            out.write(line);
            out.write('\n');
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        out.close();
    }
}
