package com.jitlogic.zico.console;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Writes the answers of the JSON API, compact and as UTF-8. A value is a {@link Map} with {@code String} keys (written
 * in the map's order, {@code null}s too), a {@link List}, a {@code String}, {@code Integer}, {@code Long}, finite
 * {@code Double}, {@code Boolean} or {@code null}; anything else is a bug and an {@link IllegalArgumentException}. The
 * position is kept on a stack of its own instead of the thread's, so there is no nesting limit. A value must not
 * contain itself.
 */
final class JsonWriter {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private final Writer out;
    /** The maps and lists that are open, the innermost first. */
    private final Deque<Level> levels = new ArrayDeque<>();

    private JsonWriter(Writer out) {
        this.out = out;
    }

    /** Writes {@code value} to {@code out}, which is flushed and stays open. */
    static void write(Object value, OutputStream out) throws IOException {
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        new JsonWriter(writer).write(value);
        writer.flush();
    }

    private void write(Object root) throws IOException {
        value(root);
        while (!levels.isEmpty()) {
            Level level = levels.peek();
            if (!level.rest.hasNext()) {
                out.write(level.end);
                levels.pop();
                continue;
            }
            if (level.begun) {
                out.write(',');
            }
            level.begun = true;
            Object next = level.rest.next();
            if (level.end == '}') {
                Map.Entry<?, ?> field = (Map.Entry<?, ?>) next;
                if (!(field.getKey() instanceof String name)) {
                    throw new IllegalArgumentException("a name in a JSON object must be a String");
                }
                string(name);
                out.write(':');
                next = field.getValue();
            }
            value(next);
        }
    }

    /** Writes a value, of a map or a list only its opening bracket. */
    private void value(Object value) throws IOException {
        if (value == null) {
            out.write("null");
        } else if (value instanceof String s) {
            string(s);
        } else if (value instanceof Integer || value instanceof Long || value instanceof Boolean
                || value instanceof Double d && Double.isFinite(d)) {
            out.write(value.toString());
        } else if (value instanceof Map<?, ?> m) {
            open('{', '}', m.entrySet().iterator());
        } else if (value instanceof List<?> l) {
            open('[', ']', l.iterator());
        } else {
            // the class only: toString of the value may call itself once per level
            throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
        }
    }

    private void open(char start, char end, Iterator<?> items) throws IOException {
        out.write(start);
        levels.push(new Level(end, items));
    }

    private void string(String s) throws IOException {
        out.write('"');
        int written = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String escape;
            if (c == '"') {
                escape = "\\\"";
            } else if (c == '\\') {
                escape = "\\\\";
            } else if (c < 0x20) {
                escape = switch (c) {
                    case '\b' -> "\\b";
                    case '\t' -> "\\t";
                    case '\n' -> "\\n";
                    case '\f' -> "\\f";
                    case '\r' -> "\\r";
                    default -> unicode(c);
                };
            } else if (!Character.isSurrogate(c)) {
                continue;
            } else if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                i++;
                continue;
            } else {
                escape = unicode(c);
            }
            out.write(s, written, i - written);
            out.write(escape);
            written = i + 1;
        }
        out.write(s, written, s.length() - written);
        out.write('"');
    }

    private static String unicode(char c) {
        return "\\u" + HEX.toHexDigits(c);
    }

    private static final class Level {

        private final char end;
        private final Iterator<?> rest;
        private boolean begun;

        Level(char end, Iterator<?> rest) {
            this.end = end;
            this.rest = rest;
        }
    }
}
