package com.jitlogic.zico.testkit;

import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One agent request as recorded in a Raw Dump: request uri, headers (names as sent, order kept) and body.
 * Equality compares the body by content.
 */
public record RawDumpEntry(String uri, Map<String, List<String>> headers, byte[] body) {

    public RawDumpEntry {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(body, "body");
        Map<String, List<String>> copy = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        }
        headers = Collections.unmodifiableMap(copy);
        body = body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    /** First value of the header {@code name}, matched case-insensitively. */
    public Optional<String> header(String name) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                return Optional.of(e.getValue().get(0));
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RawDumpEntry other
                && uri.equals(other.uri)
                && headers.equals(other.headers)
                && Arrays.equals(body, other.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uri, headers, Arrays.hashCode(body));
    }

    @Override
    public String toString() {
        String b64 = Base64.getEncoder().encodeToString(body);
        return "RawDumpEntry[uri=" + uri + ", headers=" + headers + ", body=" + body.length + " bytes "
                + (b64.length() > 24 ? b64.substring(0, 24) + "..." : b64) + "]";
    }
}
