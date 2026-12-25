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
import java.nio.channels.FileChannel;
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
import java.util.function.UnaryOperator;
import java.util.zip.GZIPOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link TraceStore} on JSON Lines segment files ({@code docs/dev/files-format.md}).
 *
 * <p>{@link #addAll} ({@link #add}: one Span) writes one line per Span, all of them under one lock with one flush, and
 * stores all its Spans or none: after a failed write the segment is closed and cut back to its length before the call,
 * or deleted if it held no Span, so writes that keep failing (a full disk) do not pile up empty segments.
 * Limits:
 * <ul>
 * <li>a crash of the JVM in the middle of a write can leave the first Spans;</li>
 * <li>if cutting the segment back fails too, Spans may stay (WARN);</li>
 * <li>a search running meanwhile may see Spans of a call that then fails;</li>
 * <li>duplicates already stored are not removed.</li>
 * </ul>
 * Reads take no lock: each call lists the segments and scans them, newest first, tolerating an incomplete tail. A
 * search parses only the metadata of each line; {@code tree} is parsed for the Spans of the page when the query asks
 * for the payload, and by {@link #get}. Retention runs at {@link #open}, after each new segment, at most once a
 * minute from {@code add} and {@code addAll}, and after a failed write.
 */
public final class FilesStore implements TraceStore {

    private static final Logger LOG = LoggerFactory.getLogger(FilesStore.class);
    private static final long RETENTION_INTERVAL_MS = 60_000;

    private final Path dir;
    private final FilesStoreConfig config; // null = read-only
    private final Clock clock;
    private final UnaryOperator<OutputStream> segmentOut; // wraps the file stream of each new segment
    /** Complete lines per segment, taken at open and kept up to date by add and retention. */
    private final Map<Path, Long> lineCounts = new ConcurrentHashMap<>();
    /** Segments already reported for unparsable lines. */
    private final Set<Path> warned = ConcurrentHashMap.newKeySet();

    // Writer state, guarded by this.
    private Segment current;
    private OutputStream out;
    private OutputStream file; // the file stream below out; the same stream without compression
    private long currentBytes;
    private long lastSeq;
    private long lastRetentionMs;

    private FilesStore(Path dir, FilesStoreConfig config, Clock clock, UnaryOperator<OutputStream> segmentOut) {
        this.dir = dir;
        this.config = config;
        this.clock = clock;
        this.segmentOut = segmentOut;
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
        return open(config, clock, UnaryOperator.identity());
    }

    /** {@code segmentOut} wraps the file stream of each new segment, below gzip: tests make writes fail with it. */
    static FilesStore open(FilesStoreConfig config, Clock clock, UnaryOperator<OutputStream> segmentOut) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(clock, "clock");
        try {
            Files.createDirectories(config.dir());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create " + config.dir(), e);
        }
        FilesStore store = new FilesStore(config.dir(), config, clock, segmentOut);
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
        return new FilesStore(dir, null, Clock.systemUTC(), UnaryOperator.identity());
    }

    @Override
    public void add(Span span) {
        addAll(List.of(span));
    }

    @Override
    public void addAll(Collection<Span> spans) {
        if (config == null) {
            throw new UnsupportedOperationException("read-only files Store");
        }
        // All lines before the first byte is written: a Span that cannot be written as a line touches no file.
        List<byte[]> lines = new ArrayList<>(spans.size());
        for (Span span : spans) {
            lines.add((SpanJson.write(SpanJson.spanNode(span, true)) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        if (lines.isEmpty()) {
            return;
        }
        synchronized (this) {
            boolean newSegment = out == null;
            try {
                if (newSegment) {
                    startSegment();
                }
                write(lines);
            } catch (IOException e) {
                // Retention here too: on a full disk no write succeeds, so nothing else would free space.
                try {
                    retention();
                } catch (RuntimeException housekeeping) {
                    e.addSuppressed(housekeeping);
                }
                throw new UncheckedIOException("cannot write segment in " + dir, e);
            }
            for (byte[] line : lines) {
                currentBytes += line.length;
            }
            lineCounts.merge(current.path(), (long) lines.size(), Long::sum);
            // Stored: a failure from here on is logged, so the caller does not see a failed add (and resend).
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
        Segment segment = new Segment(path, seq, config.compress() == Compression.GZIP);
        OutputStream opened = segmentOut.apply(Files.newOutputStream(path, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.APPEND));
        try {
            out = segment.gzip() ? new GZIPOutputStream(opened, 8192, true) : opened;
        } catch (IOException | RuntimeException | Error e) { // no room for the gzip header
            try {
                opened.close();
            } catch (IOException closing) {
                e.addSuppressed(closing);
            }
            delete(segment, "its first write failed");
            throw e;
        }
        file = opened;
        lastSeq = seq;
        current = segment;
        currentBytes = 0;
        lineCounts.put(path, 0L);
    }

    /**
     * Writes and flushes {@code lines} to the current segment; if that fails, none of them stays in it, and a segment
     * without earlier Spans is deleted.
     */
    private void write(List<byte[]> lines) throws IOException {
        Segment segment = current;
        boolean empty = currentBytes == 0;
        long length = Segments.size(current);
        try {
            for (byte[] line : lines) {
                out.write(line);
            }
            out.flush();
        } catch (IOException | RuntimeException | Error e) { // e.g. no direct memory for a large write
            // Close first: closing a gzip segment writes what it still holds, which has to be cut off too.
            try {
                finishSegmentQuietly();
            } finally {
                cutBack(segment.path(), length, e); // first: if deleting fails, at least no Span stays
                if (empty) {
                    delete(segment, "its first write failed");
                }
            }
            throw e;
        }
    }

    private static void cutBack(Path segment, long length, Throwable failure) {
        try (FileChannel file = FileChannel.open(segment, StandardOpenOption.WRITE)) {
            file.truncate(length);
        } catch (IOException e) {
            failure.addSuppressed(e);
            LOG.warn("cannot cut segment {} back to {} bytes after a failed write: {}", segment, length, e.toString());
        }
    }

    private void finishSegment() {
        if (out == null) {
            return;
        }
        // GZIPOutputStream.close() leaves the file open when it cannot write the rest of the data.
        try (OutputStream closedToo = file) {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot close segment " + current.path(), e);
        } finally {
            out = null;
            file = null;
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
