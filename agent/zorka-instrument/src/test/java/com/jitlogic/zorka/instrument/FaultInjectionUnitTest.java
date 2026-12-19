package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.FaultKit;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * Runs the fault-injection kit over every Module of {@code BuiltinModules.catalog()}: no processor may throw on a
 * null, an unexpected type or a hostile object (the agent would count it against the Module's error budget). Also
 * checks that the kit ran every processor chain of every Module with every kind of value, in both stage sequences.
 */
public class FaultInjectionUnitTest {

    private static final Pattern CHAIN = Pattern.compile("sdef (\\S+) chain (ENTER|RETURN|ERROR|SUBMIT):.*");

    @Test
    public void noProcessorOfAnyCatalogModuleThrowsOnFaultyValues() {
        FaultKit.Report report = FaultKit.run(BuiltinModules.catalog(), CatalogRuns.builtin());

        List<String> missing = new ArrayList<String>();
        Map<String, Object> kinds = FaultValues.values(null, new ArrayList<String>());
        for (Map.Entry<String, List<String>> snap : report.snapshots().entrySet()) {
            for (String line : snap.getValue()) {
                Matcher m = CHAIN.matcher(line);
                if (!m.matches()) {
                    continue;
                }
                String stage = m.group(2);
                for (Map.Entry<String, int[]> seq : FaultKit.sequences().entrySet()) {
                    if (!containsStage(seq.getValue(), stage)) {
                        continue;
                    }
                    for (String kind : kinds.keySet()) {
                        String ran = m.group(1) + " " + stage + " " + seq.getKey() + " " + kind;
                        if (!report.ran().contains(ran)) {
                            missing.add(snap.getKey() + ": not run: " + ran);
                        }
                    }
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        for (String f : report.failures()) {
            sb.append(f).append("\n    at ").append(report.sites().get(f)).append('\n');
        }
        for (String s : missing) {
            sb.append(s).append('\n');
        }
        assertTrue(report.failures().size() + " failure(s), " + missing.size() + " chain run(s) missing:\n" + sb,
            report.failures().isEmpty() && missing.isEmpty());
    }

    private static boolean containsStage(int[] stages, String name) {
        for (int s : stages) {
            if (FaultKit.stageName(s).equals(name)) {
                return true;
            }
        }
        return false;
    }
}
