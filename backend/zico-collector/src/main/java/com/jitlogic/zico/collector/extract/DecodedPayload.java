package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPayload;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;

/** A Span's trace data kept as its Call Tree, for Stores that keep it as data (files). */
public record DecodedPayload(MethodCall root) implements SpanPayload {

    private static final long PER_CALL = 64;

    public DecodedPayload {
        Objects.requireNonNull(root, "root");
    }

    /** Rough: per Method Call, attributes and exceptions, with the constants of {@link Span}'s size model. */
    @Override
    public long sizeEstimate() {
        long n = 0;
        ArrayDeque<MethodCall> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty()) {
            MethodCall c = todo.pop();
            n += PER_CALL + len(c.method());
            for (Map.Entry<String, String> e : c.attrs().entrySet()) {
                n += Span.PER_ATTR + len(e.getKey()) + len(e.getValue());
            }
            if (c.exception() != null) {
                n += c.exception().sizeEstimate();
            }
            c.children().forEach(todo::push);
        }
        return n;
    }

    private static int len(String s) {
        return s != null ? s.length() : 0;
    }
}
