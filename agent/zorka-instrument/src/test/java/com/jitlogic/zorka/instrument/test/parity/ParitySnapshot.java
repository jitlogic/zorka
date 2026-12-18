package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * What one side of a parity run registered, as canonical lines (a sorted list is a multiset), and the difference of
 * two sides. The Module side uses no BSH type.
 */
public final class ParitySnapshot {

    private static final String[] STAGES = new String[4];

    static {
        STAGES[SpyLib.ON_ENTER] = "ENTER";
        STAGES[SpyLib.ON_RETURN] = "RETURN";
        STAGES[SpyLib.ON_ERROR] = "ERROR";
        STAGES[SpyLib.ON_SUBMIT] = "SUBMIT";
    }

    private ParitySnapshot() {
    }

    /**
     * @param f  a BSH mode fixture, after {@code require("<id>.bsh")}
     * @param id Module id
     * @return lines of the script's side
     */
    public static List<String> bshLines(InstrumentFixture f, String id) {
        String script = id + ".bsh";
        List<String> lines = new ArrayList<String>();
        for (String s : f.agent().getZorkaAgent().getLoadedScripts()) {
            if (!s.equals(script) && s.endsWith(".bsh")) {
                lines.add("requires " + s.substring(0, s.length() - 4));
            }
        }
        Properties props = f.agent().getConfig().getProperties();
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("auto.") && script.equals(props.getProperty(key).trim())) {
                lines.add("trigger " + key.substring(5));
            }
        }
        shared(f, lines);
        Collections.sort(lines);
        return lines;
    }

    /**
     * @param f a registry mode fixture with the Module created
     * @param e catalog entry of the Module
     * @return lines of the Module's side
     */
    public static List<String> moduleLines(InstrumentFixture f, ModuleCatalog.Entry e) {
        List<String> lines = new ArrayList<String>();
        for (String id : f.createdModules()) {
            if (!id.equals(e.id())) {
                lines.add("requires " + id);
            }
        }
        for (String t : e.triggers()) {
            lines.add("trigger " + t);
        }
        shared(f, lines);
        Collections.sort(lines);
        return lines;
    }

    /**
     * @return {@code - <line>} for each BSH-only line, then {@code + <line>} for each Module-only one (a line the sides
     *         have n and m times is reported |n-m| times), each group sorted
     */
    public static List<String> diff(List<String> bsh, List<String> mod) {
        List<String> out = new ArrayList<String>();
        out.addAll(excess("- ", bsh, mod));
        out.addAll(excess("+ ", mod, bsh));
        return out;
    }

    private static List<String> excess(String prefix, List<String> a, List<String> b) {
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (String s : b) {
            Integer n = counts.get(s);
            counts.put(s, n == null ? 1 : n + 1);
        }
        List<String> out = new ArrayList<String>();
        for (String s : a) {
            Integer n = counts.get(s);
            if (n != null && n > 0) {
                counts.put(s, n - 1);
            } else {
                out.add(prefix + s);
            }
        }
        Collections.sort(out);
        return out;
    }

    private static void shared(InstrumentFixture f, List<String> lines) {
        for (SpyDefinition sdef : f.sdefs().values()) {
            String n = sdef.getName();
            for (SpyMatcher m : sdef.getMatcherSet().getMatchers()) {
                lines.add("sdef " + n + " match " + m);
            }
            for (int stage = 0; stage < STAGES.length; stage++) {
                for (Object probe : sdef.getProbes(stage)) {
                    lines.add("sdef " + n + " probe " + STAGES[stage] + " " + probe);
                }
                List<SpyProcessor> chain = sdef.getProcessors(stage);
                if (!chain.isEmpty()) {
                    StringBuilder sb = new StringBuilder("sdef ").append(n).append(" chain ")
                        .append(STAGES[stage]).append(':');
                    for (int i = 0; i < chain.size(); i++) {
                        sb.append(i == 0 ? " " : " | ").append(ProcessorShape.render(chain.get(i), f.symbols()));
                    }
                    lines.add(sb.toString());
                }
            }
        }
        for (SpyMatcher m : f.tracerMatchers()) {
            lines.add("tracer " + (m.hasFlags(SpyMatcher.EXCLUDE_MATCH) ? "exclude " : "include ") + m);
        }
    }
}
