package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.FaultKit;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Self-test of the fault-injection kit with the fixture Module {@code test/faulty}. */
public class FaultKitUnitTest {

    private static FaultKit.Report report;

    @BeforeClass
    public static void runKit() {
        report = FaultKit.run(TestModules.catalog(), CatalogRuns.of(TestModules.faulty(), CatalogRuns.goldenRoot()));
    }

    private static List<String> failuresOf(String sdef) {
        List<String> ret = new ArrayList<String>();
        for (String f : report.failures()) {
            if (f.contains(" " + sdef + " ")) {
                ret.add(f);
            }
        }
        return ret;
    }

    private static boolean anyContains(List<String> lines, String... parts) {
        for (String l : lines) {
            boolean all = true;
            for (String p : parts) {
                all &= l.contains(p);
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void processorCallingToStringFailsForNullAndHostileValues() {
        List<String> fs = failuresOf("TEST_FAULTY_TOSTRING");
        assertTrue(report.failures().toString(), anyContains(fs, "test/faulty TEST_FAULTY_TOSTRING ENTER", "value=null"));
        assertTrue(fs.toString(), anyContains(fs, "test/faulty TEST_FAULTY_TOSTRING ENTER", "value=HostileObject",
            "injected fault: HostileObject.toString"));
    }

    @Test
    public void processorReadingThroughDynWithNullCheckHasNoFailure() {
        assertEquals(failuresOf("TEST_SAFE_DYN").toString(), 0, failuresOf("TEST_SAFE_DYN").size());
    }

    @Test
    public void processorCallingGetterNamedInChainGetsHostileGettersThatThrows() {
        List<String> fs = failuresOf("TEST_FAULTY_GETTER");
        assertEquals(fs.toString(), 1, fs.size());
        assertTrue(fs.toString(), anyContains(fs, "test/faulty TEST_FAULTY_GETTER ENTER", "value=HostileGetters",
            "InjectedFault: injected fault: getFaultyName"));
    }

    @Test
    public void errorValueWhoseAccessorsThrowIsReportedNotRethrownByTheKit() {
        List<String> fs = failuresOf("TEST_FAULTY_RETHROW");
        // the processor's own exception is reported for every kind, with the hostile error attached as the cause
        assertTrue(fs.toString(), anyContains(fs, "test/faulty TEST_FAULTY_RETHROW ERROR", "value=HostileObject",
            "IllegalStateException: rethrown"));
        assertTrue(fs.toString(), anyContains(fs, "test/faulty TEST_FAULTY_RETHROW ERROR", "value=null",
            "IllegalStateException: rethrown"));
        assertTrue(fs.toString(), anyContains(fs, "<unprintable"));
        for (String f : report.failures()) {
            assertFalse(f, f.contains("InjectedFault: injected fault: HostileThrowable.getCause"));
        }
    }

    @Test
    public void everyChainStageRanForEveryKindAndSequence() {
        for (String kind : FaultValues.values(null, Collections.<String>emptyList()).keySet()) {
            for (String sdef : new String[]{"TEST_SAFE_DYN", "TEST_FAULTY_TOSTRING", "TEST_FAULTY_GETTER"}) {
                for (String seq : new String[]{"ENTER>RETURN>SUBMIT", "ENTER>ERROR>SUBMIT"}) {
                    assertTrue(sdef + " ENTER " + seq + " " + kind + " in " + report.ran(),
                        report.ran().contains(sdef + " ENTER " + seq + " " + kind));
                }
            }
            assertTrue("TEST_FAULTY_RETHROW ERROR in " + report.ran(),
                report.ran().contains("TEST_FAULTY_RETHROW ERROR ENTER>ERROR>SUBMIT " + kind));
        }
        assertFalse(report.snapshots().get("test/faulty").isEmpty());
    }
}
