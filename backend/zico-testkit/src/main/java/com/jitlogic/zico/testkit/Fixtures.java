package com.jitlogic.zico.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/** Recorded agent traffic shipped with the test kit. */
public final class Fixtures {

    /** {@code X-Zorka-Trace-ID} of the one trace in {@link #traces1()}. */
    public static final String TRACES1_TRACE_ID = "e510919ee436643e6ff5f80e5f8357a2";

    private Fixtures() {
    }

    /**
     * {@code traces1.txt}: one agd and one trc request of agent 2.0.3 (a single H2 {@code executeQuery} Span),
     * captured by zico 2.x.
     */
    public static List<RawDumpEntry> traces1() {
        try (InputStream in = Fixtures.class.getResourceAsStream("traces1.txt")) {
            if (in == null) {
                throw new IllegalStateException("traces1.txt not on the classpath");
            }
            return RawDumpReader.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
