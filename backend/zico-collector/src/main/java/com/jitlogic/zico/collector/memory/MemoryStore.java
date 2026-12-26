package com.jitlogic.zico.collector.memory;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * In-memory {@link TraceStore} bounded by {@link MemoryStoreConfig#maxSizeBytes()} of summed
 * {@link Span#sizeEstimate()}.
 *
 * <p>When a new Span pushes the total over the cap, the oldest Spans (by arrival) are evicted until it fits again. A
 * single Span whose own estimate exceeds the cap is dropped at once and evicts nothing. Writers are serialized;
 * readers take no lock and see weakly consistent snapshots: a search may miss or include Spans that arrive or are
 * evicted while it runs, but {@link #status()} never reports more than the cap.
 */
public final class MemoryStore implements TraceStore {

    /** Stored Spans and their summed size estimate, published together. */
    private record Usage(long spans, long bytes) {
    }

    private final long maxSizeBytes;
    private final ConcurrentSkipListMap<Long, Span> spans = new ConcurrentSkipListMap<>();
    private final ConcurrentHashMap<String, ConcurrentSkipListMap<Long, Span>> byTrace = new ConcurrentHashMap<>();
    private final ReentrantLock writer = new ReentrantLock();
    private long nextSeq;
    private volatile Usage usage = new Usage(0, 0);

    public MemoryStore(MemoryStoreConfig config) {
        this.maxSizeBytes = Objects.requireNonNull(config, "config").maxSizeBytes();
    }

    @Override
    public void add(Span span) {
        addAll(List.of(span));
    }

    /**
     * Adds the Spans in iteration order, with the same result as {@link #add} for each, but as one write:
     * {@link #status()} changes once, after the last Span.
     *
     * <p>After an {@link Exception} the Store is as before the call. After an {@link Error} there is no such promise:
     * an {@link OutOfMemoryError} between two Spans may leave a part of them stored.
     */
    @Override
    public void addAll(Collection<Span> batch) {
        // whatever can throw an Exception happens here, before the Store is touched
        List<Span> added = List.copyOf(batch);
        if (added.isEmpty()) {
            return;
        }
        long[] sizes = new long[added.size()];
        for (int i = 0; i < sizes.length; i++) {
            Objects.requireNonNull(added.get(i).traceId(), "traceId");
            sizes[i] = added.get(i).sizeEstimate();
        }
        writer.lock();
        try {
            long count = usage.spans();
            long bytes = usage.bytes();
            try {
                for (int i = 0; i < sizes.length; i++) {
                    long seq = nextSeq++;
                    if (sizes[i] > maxSizeBytes) {
                        continue; // can never fit: dropped at once, nothing older is evicted for it
                    }
                    Span span = added.get(i);
                    spans.put(seq, span);
                    byTrace.computeIfAbsent(span.traceId(), k -> new ConcurrentSkipListMap<>()).put(seq, span);
                    count++;
                    bytes += sizes[i];
                    while (bytes > maxSizeBytes) {
                        Map.Entry<Long, Span> oldest = spans.pollFirstEntry();
                        Span old = oldest.getValue();
                        byTrace.computeIfPresent(old.traceId(), (k, trace) -> {
                            trace.remove(oldest.getKey());
                            return trace.isEmpty() ? null : trace;
                        });
                        count--;
                        bytes -= old.sizeEstimate();
                    }
                }
            } finally {
                usage = new Usage(count, bytes); // published after eviction: readers never see bytes > max
            }
        } finally {
            writer.unlock();
        }
    }

    @Override
    public SpanPage search(SpanQuery query) {
        Matcher matcher = new Matcher(query);
        Collection<Span> candidates;
        if (query.traceId() != null) {
            ConcurrentSkipListMap<Long, Span> trace = byTrace.get(query.traceId());
            if (trace == null) {
                return new SpanPage(List.of(), false);
            }
            candidates = trace.descendingMap().values();
        } else {
            candidates = spans.descendingMap().values();
        }
        List<Span> out = new ArrayList<>(Math.min(query.limit(), 64));
        int skipped = 0;
        for (Span s : candidates) {
            if (!matcher.test(s)) {
                continue;
            }
            if (skipped < query.offset()) {
                skipped++;
            } else if (out.size() < query.limit()) {
                out.add(query.withPayload() ? s : s.withPayload(null));
            } else {
                return new SpanPage(out, true);
            }
        }
        return new SpanPage(out, false);
    }

    @Override
    public Optional<Span> get(String traceId, long spanId) {
        ConcurrentSkipListMap<Long, Span> trace = byTrace.get(traceId.toLowerCase(Locale.ROOT));
        if (trace == null) {
            return Optional.empty();
        }
        for (Span s : trace.descendingMap().values()) {
            if (s.spanId() == spanId) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    @Override
    public Map<String, Integer> spanCounts(Collection<String> traceIds) {
        Map<String, Integer> out = new HashMap<>();
        for (String id : traceIds) {
            ConcurrentSkipListMap<Long, Span> trace = byTrace.get(id.toLowerCase(Locale.ROOT));
            int n = trace != null ? trace.size() : 0;
            if (n > 0) {
                out.put(id, n);
            }
        }
        return out;
    }

    @Override
    public SortedSet<String> attrNames() {
        SortedSet<String> names = new TreeSet<>();
        for (Span s : spans.values()) {
            names.addAll(s.attrs().keySet());
        }
        return names;
    }

    @Override
    public List<String> attrValues(String key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        TreeSet<String> values = new TreeSet<>();
        for (Span s : spans.values()) {
            String v = s.attrs().get(key);
            if (v != null) {
                values.add(v);
                if (values.size() > limit) {
                    values.pollLast();
                }
            }
        }
        return new ArrayList<>(values);
    }

    @Override
    public StoreStatus status() {
        Usage u = usage;
        return new StoreStatus("memory", true, u.spans(), u.bytes(), maxSizeBytes, null);
    }

    /** The filters of one {@link SpanQuery}, prepared once: lower-cased text, bounds in epoch ms. */
    private static final class Matcher {
        private final Long spanId;
        private final boolean rootsOnly;
        private final boolean errorsOnly;
        private final long minDurationNs;
        private final long fromMs;
        private final long toMs;
        private final Map<String, String> attrs;
        private final String text;

        Matcher(SpanQuery q) {
            spanId = q.spanId();
            rootsOnly = q.rootsOnly();
            errorsOnly = q.errorsOnly();
            minDurationNs = q.minDurationNs();
            fromMs = q.from() != null ? ceilMillis(q.from()) : Long.MIN_VALUE;
            toMs = q.to() != null ? ceilMillis(q.to()) : Long.MAX_VALUE;
            attrs = q.attrs();
            text = q.text() != null && !q.text().isEmpty() ? q.text().toLowerCase(Locale.ROOT) : null;
        }

        boolean test(Span s) {
            if (spanId != null && s.spanId() != spanId) {
                return false;
            }
            if (rootsOnly && !s.isRoot()) {
                return false;
            }
            if (errorsOnly && !s.error()) {
                return false;
            }
            if (s.durationNs() < minDurationNs) {
                return false;
            }
            if (s.tstamp() < fromMs || s.tstamp() >= toMs) {
                return false;
            }
            for (Map.Entry<String, String> a : attrs.entrySet()) {
                if (!a.getValue().equals(s.attrs().get(a.getKey()))) {
                    return false;
                }
            }
            return text == null || textMatches(s);
        }

        private boolean textMatches(Span s) {
            String name = (s.klass() != null ? s.klass() : "") + "." + (s.method() != null ? s.method() : "");
            if (name.toLowerCase(Locale.ROOT).contains(text)) {
                return true;
            }
            for (Map.Entry<String, String> a : s.attrs().entrySet()) {
                if (a.getKey().toLowerCase(Locale.ROOT).contains(text)
                        || a.getValue().toLowerCase(Locale.ROOT).contains(text)) {
                    return true;
                }
            }
            return false;
        }

        /** Epoch ms, a sub-millisecond part rounded up: {@code from <= tstamp < to} then holds for the Instant. */
        private static long ceilMillis(Instant t) {
            try {
                return Math.multiplyExact(t.getEpochSecond(), 1000L) + (t.getNano() + 999_999) / 1_000_000;
            } catch (ArithmeticException e) {
                return t.getEpochSecond() < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
            }
        }
    }
}
