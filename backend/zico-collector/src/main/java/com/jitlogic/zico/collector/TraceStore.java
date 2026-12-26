package com.jitlogic.zico.collector;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;

/**
 * Where Spans are kept. Every implementation honours this contract:
 *
 * <ul>
 * <li>All methods are thread-safe: {@link #add} runs on HTTP request threads concurrently with searches, and
 * never waits for a running search.</li>
 * <li>{@link #search} applies the filters of {@link SpanQuery} (AND-combined) and returns newest first = reverse
 * arrival order (order of {@code add}), not {@code tstamp}: nested Spans arrive before their parent.
 * {@link SpanPage#more()} = further matches exist after {@code offset + limit}.</li>
 * <li>Payload: {@code search} returns Spans with {@code payload == null} unless {@link SpanQuery#withPayload()};
 * {@link #get} always returns the payload.</li>
 * <li>{@link #spanCounts}: number of stored Spans per given Trace ID; IDs with none are absent.</li>
 * <li>{@link #attrNames}: all attribute keys, ascending. {@link #attrValues}: distinct values of {@code key},
 * ascending, the first {@code limit} (no fixed cap); empty for an unknown key.</li>
 * <li>A Span evicted or added during a call may or may not appear in its result.</li>
 * </ul>
 */
public interface TraceStore extends AutoCloseable {

    void add(Span span);

    /**
     * Adds the Spans in iteration order. What is stored after an exception depends on the Store: see the
     * implementation for what a caller may expect then.
     */
    default void addAll(Collection<Span> spans) {
        for (Span s : spans) {
            add(s);
        }
    }

    SpanPage search(SpanQuery query);

    /** The Span with its payload. */
    Optional<Span> get(String traceId, long spanId);

    Map<String, Integer> spanCounts(Collection<String> traceIds);

    SortedSet<String> attrNames();

    List<String> attrValues(String key, int limit);

    StoreStatus status();

    /** Starts a new storage segment; Stores without segments throw {@link UnsupportedOperationException}. */
    default void rotate() {
        throw new UnsupportedOperationException("rotate");
    }

    @Override
    default void close() {
    }
}
