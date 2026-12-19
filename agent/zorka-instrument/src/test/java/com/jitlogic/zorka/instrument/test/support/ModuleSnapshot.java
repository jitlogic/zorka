package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.SpyMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a created Module registered in an agent, as canonical sorted lines (a sorted list is a multiset):
 *
 * <pre>
 * requires &lt;id&gt;                                   another Module created with it
 * trigger &lt;class prefix&gt;                          a Module Trigger of its catalog entry
 * sdef &lt;name&gt; match &lt;matcher&gt;                   a matcher of a spy definition
 * sdef &lt;name&gt; probe &lt;STAGE&gt; &lt;probe&gt;             a probe
 * sdef &lt;name&gt; chain &lt;STAGE&gt;: &lt;p1&gt; | &lt;p2&gt; ...    a processor chain ({@link ProcessorShape})
 * tracer include|exclude &lt;matcher&gt;               a tracer matcher
 * </pre>
 */
public final class ModuleSnapshot {

    private static final String[] STAGES = new String[4];

    static {
        STAGES[SpyLib.ON_ENTER] = "ENTER";
        STAGES[SpyLib.ON_RETURN] = "RETURN";
        STAGES[SpyLib.ON_ERROR] = "ERROR";
        STAGES[SpyLib.ON_SUBMIT] = "SUBMIT";
    }

    private ModuleSnapshot() {
    }

    /**
     * @param f a fixture with the Module created
     * @param e catalog entry of the Module
     * @return lines of what the agent registered, sorted
     */
    public static List<String> lines(InstrumentFixture f, ModuleCatalog.Entry e) {
        List<String> lines = new ArrayList<String>();
        for (String id : f.createdModules()) {
            if (!id.equals(e.id())) {
                lines.add("requires " + id);
            }
        }
        for (String t : e.triggers()) {
            lines.add("trigger " + t);
        }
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
        Collections.sort(lines);
        return lines;
    }

    /**
     * @return {@code - <line>} for each line only in {@code expected}, then {@code + <line>} for each line only in
     *         {@code actual} (a line the sides have n and m times is reported |n-m| times), each group sorted
     */
    public static List<String> diff(List<String> expected, List<String> actual) {
        List<String> out = new ArrayList<String>();
        out.addAll(excess("- ", expected, actual));
        out.addAll(excess("+ ", actual, expected));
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
}
