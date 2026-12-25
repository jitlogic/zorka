package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.spy.SpyDefinition;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The one way for a test to say "no processor threw". {@code SPY_ERRORS} alone does not say it: it counts only what
 * escaped the whole dispatch, while the dispatch contains what a Module's processor throws and counts it in that
 * Module's {@link ModuleFaults}. Both are checked here. Uses no JUnit, like the other support classes.
 *
 * <p>Not seen: errors of processors run by {@link InstrumentFixture#run} (they reach the test by themselves) and
 * definitions without a Module.</p>
 */
public final class ProcessorFaults {

    private ProcessorFaults() {
    }

    /** No processor threw since the fixture started. */
    public static void assertNone(InstrumentFixture f) {
        assertCount(f, 0);
    }

    /**
     * Since the fixture started, the processors of its Modules threw exactly {@code expected} times in total, and no
     * error escaped the dispatch.
     */
    public static void assertCount(InstrumentFixture f, long expected) {
        // one ModuleFaults is shared by all definitions of a Module
        Map<ModuleFaults, List<String>> modules = new IdentityHashMap<ModuleFaults, List<String>>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            ModuleFaults faults = sdef.getFaults();
            if (faults != null) {
                modules.computeIfAbsent(faults, k -> new ArrayList<String>()).add(sdef.getName());
            }
        }
        long total = 0;
        StringBuilder faulty = new StringBuilder();
        for (Map.Entry<ModuleFaults, List<String>> e : modules.entrySet()) {
            long errors = e.getKey().errors();
            total += errors;
            if (errors > 0) {
                faulty.append("; ").append(e.getKey().moduleId()).append(": ").append(errors)
                    .append(" in one of ").append(e.getValue());
            }
        }
        long escaped = f.spyErrors();
        if (total != expected || escaped != 0) {
            throw new AssertionError("expected " + expected + " processor errors, got " + total + faulty
                + "; SPY_ERRORS (escaped the dispatch): " + escaped
                + "; the first stack trace of a Module is logged at WARN (\"Error in module\")");
        }
    }
}
