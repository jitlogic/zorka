package com.jitlogic.zico.collector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;

/**
 * Test {@link TraceStore} that only records added Spans, in arrival order (thread-safe). Every query method throws
 * {@link UnsupportedOperationException}.
 */
public class RecordingStore implements TraceStore {

    private final List<Span> spans = new ArrayList<>();

    @Override
    public synchronized void add(Span span) {
        spans.add(span);
    }

    /** Copy of the Spans added so far, in arrival order. */
    public synchronized List<Span> spans() {
        return List.copyOf(spans);
    }

    @Override
    public SpanPage search(SpanQuery query) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Span> get(String traceId, long spanId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Map<String, Integer> spanCounts(Collection<String> traceIds) {
        throw new UnsupportedOperationException();
    }

    @Override
    public SortedSet<String> attrNames() {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<String> attrValues(String key, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public StoreStatus status() {
        throw new UnsupportedOperationException();
    }
}
