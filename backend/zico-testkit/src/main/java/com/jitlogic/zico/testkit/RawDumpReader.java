package com.jitlogic.zico.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads a Raw Dump: one JSON object per line ({@code uri}, {@code headers}, {@code body} in Base64). */
public final class RawDumpReader {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private RawDumpReader() {
    }

    public static List<RawDumpEntry> read(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return read(in);
        }
    }

    /** Reads all entries; blank lines are skipped, a bad line raises {@link IllegalArgumentException}. */
    public static List<RawDumpEntry> read(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        List<RawDumpEntry> entries = new ArrayList<>();
        int lineNo = 0;
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            lineNo++;
            if (line.isBlank()) {
                continue;
            }
            try {
                entries.add(parse(line));
            } catch (JacksonException | IllegalArgumentException e) {
                throw new IllegalArgumentException("Raw Dump line " + lineNo + ": " + e.getMessage(), e);
            }
        }
        return entries;
    }

    private static RawDumpEntry parse(String line) {
        JsonNode node = MAPPER.readTree(line);
        if (!node.isObject()) {
            throw new IllegalArgumentException("not a JSON object");
        }
        JsonNode uri = node.get("uri");
        JsonNode body = node.get("body");
        if (uri == null || !uri.isString() || body == null || !body.isString()) {
            throw new IllegalArgumentException("missing uri or body");
        }
        Map<String, List<String>> headers = new LinkedHashMap<>();
        JsonNode hdrs = node.get("headers");
        if (hdrs != null && !hdrs.isNull()) {
            if (!hdrs.isObject()) {
                throw new IllegalArgumentException("headers is not an object");
            }
            for (Map.Entry<String, JsonNode> h : hdrs.properties()) {
                List<String> values = new ArrayList<>();
                if (h.getValue().isArray()) {
                    for (JsonNode v : h.getValue()) {
                        values.add(v.asString());
                    }
                } else {
                    values.add(h.getValue().asString());
                }
                headers.put(h.getKey(), values);
            }
        }
        return new RawDumpEntry(uri.asString(), headers, Base64.getDecoder().decode(body.asString()));
    }
}
