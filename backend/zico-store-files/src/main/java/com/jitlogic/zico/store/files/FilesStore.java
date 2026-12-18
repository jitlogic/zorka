package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.store.files.Segments.Segment;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link TraceStore} on JSON Lines segment files ({@code docs/dev/files-format.md}).
 *
 * <p>{@link #add} is synchronized and writes and flushes one line per Span. Reads take no lock: each call lists the
 * segments and scans them, newest first, tolerating an incomplete tail. A search parses only the metadata of each
 * line; {@code tree} is parsed for the Spans of the page when the query asks for the payload, and by {@link #get}.
 * Retention runs at {@link #open}, after each new segment and at most once a minute from {@code add}.
 */
public final class FilesStore implements TraceStore {

    private static final Logger LOG = LoggerFactory.getLogger(FilesStore.class);
    private static final long RETENTION_INTERVAL_MS = 60_000;

    private final Path dir;
    private final FilesStoreConfig config; // null = read-only
    private final Clock clock;
    /** Complete lines per segment, taken at open and kept up to date by add and retention. */
    private final Map<Path, Long> lineCounts = new ConcurrentHashMap<>();
    /** Segments already reported for unparsable lines. */
    private final Set<Path> warned = ConcurrentHashMap.newKeySet();

    // Writer state, guarded by this.
    private Segment current;
    private OutputStream out;
    private long currentBytes;
    private long lastSeq;
    private long lastRetentionMs;

    private FilesStore(Path dir, FilesStoreConfig config, Clock clock) {
        this.dir = dir;
        this.config = config;
        this.clock = clock;
        for (Segment s : Segments.list(dir)) {
            lineCounts.put(s.path(), Segments.countLines(s));
            lastSeq = Math.max(lastSeq, s.seq());
        }
    }

    /**
     * A read-write Store on {@code config.dir()}, created if missing. Runs retention; creates no segment (the first
     * {@code add} does).
     *
     * @throws UncheckedIOException if the directory cannot be created or listed
     */
    public static FilesStore open(FilesStoreConfig config, Clock clock) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(clock, "clock");
        try {
            Files.createDirectories(config.dir());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create " + config.dir(), e);
        }
        FilesStore store = new FilesStore(config.dir(), config, clock);
        synchronized (store) {
            store.retention();
        }
        return store;
    }

    /**
     * A read-only Store on an existing directory: {@link #add} and {@link #rotate} throw
     * {@link UnsupportedOperationException}; nothing is deleted.
     *
     * @throws IllegalArgumentException if {@code dir} is not an existing directory
     */
    public static FilesStore readOnly(Path dir) {
        Objects.requireNonNull(dir, "dir");
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException("not a directory: " + dir);
        }
        return new FilesStore(dir, null, Clock.systemUTC());
    }

    @Override
    public void add(Span span) {
        Objects.requireNonNull(span, "span");
        if (config == null) {
            throw new UnsupportedOperationException("read-only files Store");
        }
        byte[] line = (SpanJson.write(SpanJson.spanNode(span, true)) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (this) {
            boolean newSegment = out == null;
            try {
                if (newSegment) {
                    startSegment();
                }
                out.write(line);
                out.flush();
            } catch (IOException e) {
                finishSegmentQuietly();
                throw new UncheckedIOException("cannot write segment in " + dir, e);
            }
            currentBytes += line.length;
            lineCounts.merge(current.path(), 1L, Long::sum);
            // The Span is stored: a failure from here on is logged, so the caller does not see a failed add (and resend).
            try {
                if (currentBytes >= config.segmentSizeBytes()) {
                    finishSegment();
                }
                if (newSegment || clock.millis() - lastRetentionMs >= RETENTION_INTERVAL_MS) {
                    retention();
                }
            } catch (RuntimeException e) {
                LOG.warn("segment housekeeping in {} failed after a write: {}", dir, e.toString());
            }
        }
    }

    /** Closes the current segment; the next {@code add} starts a new one. */
    @Override
    public void rotate() {
        if (config == null) {
            throw new UnsupportedOperationException("read-only files Store");
        }
        synchronized (this) {
            finishSegment();
        }
    }

    /** Finishes the current segment (gzip trailer included). */
    @Override
    public synchronized void close() {
        finishSegment();
    }

    @Override
    public SpanPage search(SpanQuery query) {
        SpanFilter filter = new SpanFilter(query);
        // In long: offset + limit + 1 overflows int for an offset near Integer.MAX_VALUE.
        long offset = query.offset();
        long need = offset + query.limit() + 1; // one more than the page tells SpanPage.more
        long skipped = 0; // matches before the page: counted, not kept
        List<Match> found = new ArrayList<>(); // matches from the page start on, newest first
        List<Segment> segments = Segments.list(dir);
        for (int i = segments.size() - 1; i >= 0 && skipped + found.size() < need; i--) {
            long want = need - skipped - found.size();
            ArrayDeque<Match> last = new ArrayDeque<>((int) Math.min(want, 1024));
            scan(segments.get(i), (line, span) -> {
                if (filter.test(span)) {
                    if (last.size() == want) {
                        last.pollFirst();
                    }
                    last.addLast(new Match(query.withPayload() ? line : null, span));
                }
            });
            while (!last.isEmpty()) {
                Match m = last.pollLast();
                if (skipped < offset) {
                    skipped++;
                } else {
                    found.add(m);
                }
            }
        }
        int size = Math.min(query.limit(), found.size());
        List<Span> page = new ArrayList<>(size);
        for (Match m : found.subList(0, size)) {
            page.add(query.withPayload() ? SpanJson.parseLine(m.line(), true) : m.span());
        }
        return new SpanPage(page, found.size() > query.limit());
    }

    @Override
    public Optional<Span> get(String traceId, long spanId) {
        String id = traceId.toLowerCase(Locale.ROOT);
        List<Segment> segments = Segments.list(dir);
        for (int i = segments.size() - 1; i >= 0; i--) {
            String[] newest = {null};
            scan(segments.get(i), (line, span) -> {
                if (span.spanId() == spanId && id.equals(span.traceId())) {
                    newest[0] = line;
                }
            });
            if (newest[0] != null) {
                return Optional.of(SpanJson.parseLine(newest[0], true));
            }
        }
        return Optional.empty();
    }

    @Override
    public Map<String, Integer> spanCounts(Collection<String> traceIds) {
        Map<String, Integer> byId = new HashMap<>();
        for (String id : traceIds) {
            byId.put(id.toLowerCase(Locale.ROOT), 0);
        }
        scanAll(span -> byId.computeIfPresent(span.traceId(), (k, n) -> n + 1));
        Map<String, Integer> out = new HashMap<>();
        for (String id : traceIds) {
            int n = byId.get(id.toLowerCase(Locale.ROOT));
            if (n > 0) {
                out.put(id, n);
            }
        }
        return out;
    }

    @Override
    public SortedSet<String> attrNames() {
        SortedSet<String> names = new TreeSet<>();
        scanAll(span -> names.addAll(span.attrs().keySet()));
        return names;
    }

    @Override
    public List<String> attrValues(String key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        TreeSet<String> values = new TreeSet<>();
        scanAll(span -> {
            String v = span.attrs().get(key);
            if (v != null) {
                values.add(v);
                if (values.size() > limit) {
                    values.pollLast();
                }
            }
        });
        return new ArrayList<>(values);
    }

    @Override
    public StoreStatus status() {
        long maxBytes = config != null ? config.maxSizeBytes() : -1;
        if (!Files.isDirectory(dir) || !Files.isReadable(dir)) {
            return new StoreStatus("files", false, -1, -1, maxBytes, "directory not readable: " + dir);
        }
        long used = 0;
        try {
            for (Segment s : Segments.list(dir)) {
                used += Segments.size(s);
            }
        } catch (UncheckedIOException e) {
            return new StoreStatus("files", false, -1, -1, maxBytes, "cannot list " + dir + ": " + e.getMessage());
        }
        long spans = lineCounts.values().stream().mapToLong(Long::longValue).sum();
        return new StoreStatus("files", true, spans, used, maxBytes, null);
    }

    private record Match(String line, Span span) {
    }

    private interface LineConsumer {
        void accept(String line, Span metadata);
    }

    private void scanAll(Consumer<Span> consumer) {
        for (Segment s : Segments.list(dir)) {
            scan(s, (line, span) -> consumer.accept(span));
        }
    }

    /**
     * The parsed metadata of every line of one segment. Unparsable lines are skipped, and damaged gzip data ends the
     * segment; either gives one WARN per segment.
     */
    private void scan(Segment s, LineConsumer consumer) {
        int[] bad = {0};
        boolean damaged = Segments.readLines(s, line -> {
            Span span;
            try {
                span = SpanJson.parseLine(line, false);
            } catch (IllegalArgumentException e) {
                bad[0]++;
                return;
            }
            consumer.accept(line, span);
        });
        if ((bad[0] > 0 || damaged) && warned.add(s.path())) {
            if (damaged) {
                LOG.warn("damaged gzip data ends segment {}; skipped {} unparsable line(s) before it", s.path(),
                        bad[0]);
            } else {
                LOG.warn("skipped {} unparsable line(s) in segment {}", bad[0], s.path());
            }
        }
    }

    // ---- writer, under this lock ----

    private void startSegment() throws IOException {
        for (Segment s : Segments.list(dir)) {
            lastSeq = Math.max(lastSeq, s.seq());
        }
        long seq = lastSeq + 1;
        Path path = dir.resolve(Segments.name(clock.instant(), seq, config.compress()));
        OutputStream file = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.APPEND);
        try {
            out = config.compress() == Compression.GZIP ? new GZIPOutputStream(file, 8192, true) : file;
        } catch (IOException e) {
            file.close();
            throw e;
        }
        lastSeq = seq;
        current = new Segment(path, seq, config.compress() == Compression.GZIP);
        currentBytes = 0;
        lineCounts.put(path, 0L);
    }

    private void finishSegment() {
        if (out == null) {
            return;
        }
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot close segment " + current.path(), e);
        } finally {
            out = null;
            current = null;
        }
    }

    private void finishSegmentQuietly() {
        try {
            finishSegment();
        } catch (UncheckedIOException e) {
            LOG.debug("closing a failed segment", e);
        }
    }

    /** Deletes segments older than max-age, then the oldest beyond max-size; never the current one. */
    private void retention() {
        lastRetentionMs = clock.millis();
        Path keep = current != null ? current.path() : null;
        List<Segment> segments = new ArrayList<>(Segments.list(dir));
        if (config.maxAge() != null) {
            Instant cutoff = clock.instant().minus(config.maxAge());
            segments.removeIf(s -> !s.path().equals(keep) && modifiedBefore(s, cutoff) && delete(s, "older than "
                    + config.maxAge()));
        }
        long total = 0;
        long[] sizes = new long[segments.size()];
        for (int i = 0; i < sizes.length; i++) {
            sizes[i] = Segments.size(segments.get(i));
            total += sizes[i];
        }
        for (int i = 0; i < sizes.length && total > config.maxSizeBytes(); i++) {
            Segment s = segments.get(i);
            if (!s.path().equals(keep) && delete(s, "beyond max-size " + config.maxSizeBytes())) {
                total -= sizes[i];
            }
        }
    }

    private static boolean modifiedBefore(Segment s, Instant cutoff) {
        try {
            return Files.getLastModifiedTime(s.path()).toInstant().isBefore(cutoff);
        } catch (NoSuchFileException e) {
            return false;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean delete(Segment s, String reason) {
        try {
            Files.deleteIfExists(s.path());
        } catch (IOException e) {
            LOG.warn("cannot delete segment {}: {}", s.path(), e.toString());
            return false;
        }
        lineCounts.remove(s.path());
        warned.remove(s.path());
        LOG.info("deleted segment {} ({})", s.path().getFileName(), reason);
        return true;
    }
}
