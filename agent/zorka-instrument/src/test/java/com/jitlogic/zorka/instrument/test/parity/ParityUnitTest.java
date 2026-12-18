package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Runs the parity harness for every Module of {@code BuiltinModules.catalog()}, or for the one named by
 * {@code -Dparity.module=<id>}. A port adds {@code parity/<module id>.txt} when its Module differs from the script.
 */
public class ParityUnitTest {

    @Test
    public void everyBuiltinModuleDoesWhatItsScriptDid() {
        ModuleCatalog catalog = BuiltinModules.catalog();
        String only = System.getProperty("parity.module");
        List<String> ids = new ArrayList<String>();
        if (only != null && !only.trim().isEmpty() && !only.startsWith("${")) {
            ids.add(only.trim());
        } else {
            for (ModuleCatalog.Entry e : catalog.entries()) {
                ids.add(e.id());
            }
        }
        List<ParityResult> results = new ParityHarness(catalog, ParityHarness.classpathSource("parity/")).runAll(ids);
        assertEquals(ids.size(), results.size());
        String report = ParityHarness.report(results);
        assertTrue(report, report.isEmpty());
    }
}
