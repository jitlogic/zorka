package com.jitlogic.zico.store.files;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

/** Segment files: naming, listing and tolerant line reading. */
final class Segments {

    static final Pattern NAME = Pattern.compile("spans-(\\d{8}-\\d{6})-(\\d{6,})\\.jsonl(\\.gz)?");

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final int CHUNK = 64 * 1024;

    /** One segment file. */
    record Segment(Path path, long seq, boolean gzip) {
    }

    private Segments() {
    }

    static String name(Instant created, long seq, Compression compress) {
        return String.format("spans-%s-%06d.jsonl%s", STAMP.format(created), seq,
                compress == Compression.GZIP ? ".gz" : "");
    }

    /** The segments in {@code dir}, ascending {@code seq}; other files are ignored. */
    static List<Segment> list(Path dir) {
        List<Segment> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.forEach(p -> {
                Matcher m = NAME.matcher(p.getFileName().toString());
                if (m.matches()) {
                    try {
                        out.add(new Segment(p, Long.parseLong(m.group(2)), m.group(3) != null));
                    } catch (NumberFormatException e) {
                        // a seq beyond long: not one of ours
                    }
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list segments in " + dir, e);
        }
        out.sort(Comparator.comparingLong(Segment::seq));
        return out;
    }

    /** On-disk size; 0 for a segment deleted meanwhile. */
    static long size(Segment s) {
        try {
            return Files.size(s.path());
        } catch (NoSuchFileException e) {
            return 0;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Passes every complete line (ended by {@code \n}) of the segment to {@code line}, in file order; empty lines are
     * skipped. An incomplete last line, a gzip stream cut short (no header or trailer yet: {@link EOFException}) and a
     * segment deleted meanwhile end the reading quietly.
     *
     * @return true if gzip data is damaged ({@link ZipException}: bad header, data or trailer), which ended the reading
     *         early; the caller reports it
     */
    static boolean readLines(Segment s, Consumer<String> line) {
        InputStream file;
        try {
            file = Files.newInputStream(s.path());
        } catch (NoSuchFileException e) {
            return false; // deleted by retention meanwhile
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read segment " + s.path(), e);
        }
        try (InputStream f = file; InputStream in = s.gzip() ? new GZIPInputStream(f, CHUNK) : f) {
            byte[] buf = new byte[CHUNK];
            byte[] pending = new byte[CHUNK]; // the start of a line that spans chunks; grows by doubling
            int pendingLen = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                int start = 0;
                for (int i = 0; i < n; i++) {
                    if (buf[i] == '\n') {
                        String text;
                        if (pendingLen > 0) {
                            pending = append(pending, pendingLen, buf, start, i - start);
                            text = new String(pending, 0, pendingLen + i - start, StandardCharsets.UTF_8);
                            pendingLen = 0;
                        } else {
                            text = new String(buf, start, i - start, StandardCharsets.UTF_8);
                        }
                        if (!text.isBlank()) {
                            line.accept(text);
                        }
                        start = i + 1;
                    }
                }
                if (start < n) {
                    pending = append(pending, pendingLen, buf, start, n - start);
                    pendingLen += n - start;
                }
            }
            return false;
        } catch (EOFException e) {
            if (s.gzip()) {
                return false; // a gzip segment still being written, or cut by a crash
            }
            throw new UncheckedIOException("cannot read segment " + s.path(), e);
        } catch (ZipException e) {
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read segment " + s.path(), e);
        }
    }

    /** {@code len} bytes of {@code src} appended after the first {@code used} bytes of {@code dst}, grown if needed. */
    private static byte[] append(byte[] dst, int used, byte[] src, int from, int len) {
        byte[] out = dst;
        if (used + len > dst.length) {
            out = Arrays.copyOf(dst, Math.max(dst.length * 2, used + len));
        }
        System.arraycopy(src, from, out, used, len);
        return out;
    }

    /** Complete lines of the segment. */
    static long countLines(Segment s) {
        long[] n = {0};
        readLines(s, l -> n[0]++);
        return n[0];
    }
}
