package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.plugins.InjectContextProcessor;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.Collections;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** The skip of a carrier that cannot be written (Spec § injectContext step 6), as seen from a Module's chain. */
public final class ReadOnlyCarriers {

    /** Fixture property that makes {@code InjectContextProcessor} log at debug level. */
    public static final String DEBUG_LOG = "log." + InjectContextProcessor.class.getName();

    private ReadOnlyCarriers() {
    }

    /**
     * Runs the {@code ON_ENTER} chain of {@code probe} twice on a carrier whose writes throw. The fixture must have been
     * started with {@link #DEBUG_LOG} {@code = DEBUG}. Asserts: no exception, a {@code span.kind}, one write attempt per
     * run (the processor stops at the first failure), one debug line of the processor, no warning (none from
     * {@code Dyn}), and no agent error.
     *
     * @param records a fresh record per run, holding the carrier and a {@code DTRACE} context
     * @param writes  write attempts made on the carrier so far, failed ones included
     */
    public static void assertSkipped(InstrumentFixture fixture, String probe, Supplier<Map<String, Object>> records,
                                     IntSupplier writes) {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        try (LogCapture log = LogCapture.start()) {
            fixture.run(probe, records.get(), SpyLib.ON_ENTER);
            if (fixture.traceAttrs().get("span.kind") == null) {
                throw new AssertionError(probe + ": no span.kind in " + fixture.traceAttrs());
            }
            fixture.run(probe, records.get(), SpyLib.ON_ENTER);

            check(probe + ": write attempts (one per run)", 2, writes.getAsInt());
            check(probe + ": debug lines of InjectContextProcessor", 1,
                log.lines(ZorkaLogLevel.DEBUG, InjectContextProcessor.class.getSimpleName()).size());
            check(probe + ": warnings", Collections.emptyList(), log.lines(ZorkaLogLevel.WARN));
            check(probe + ": SPY_ERRORS", errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        }
    }

    private static void check(String what, Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError(what + ": expected " + expected + " but was " + actual);
        }
    }
}
