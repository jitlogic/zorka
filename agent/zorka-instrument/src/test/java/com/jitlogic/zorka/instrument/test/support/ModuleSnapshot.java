package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.mod.GaugeSetDeclaration;
import com.jitlogic.zorka.core.mod.MetricDeclaration;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.mod.ProbeGroupImpl;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.SpyMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a created Module registered in an agent, as canonical sorted lines (a sorted list is a multiset):
 *
 * <pre>
 * requires &lt;id&gt;                                   another Module created with it
 * trigger &lt;class prefix&gt;                          a Module Trigger of its catalog entry
 * group &lt;name&gt; optional=&lt;yes|no&gt; enabled=&lt;yes|no&gt;   a Probe Group a created Module declared (once per name)
 * sdef &lt;name&gt; group &lt;group&gt;                    the Probe Group a definition was registered through (when any)
 * sdef &lt;name&gt; guard &lt;guard&gt;                    the re-entry guard of a definition (when any)
 * sdef &lt;name&gt; match &lt;matcher&gt;                   a matcher of a spy definition
 * sdef &lt;name&gt; probe &lt;STAGE&gt; &lt;probe&gt;             a probe
 * sdef &lt;name&gt; chain &lt;STAGE&gt;: &lt;p1&gt; | &lt;p2&gt; ...    a processor chain ({@link ProcessorShape})
 * metric &lt;call|counter|gauge&gt; &lt;otelName&gt; unit=&lt;unit&gt; zabbix=&lt;family|-&gt; labels=&lt;a,b&gt; group=&lt;group|-&gt;
 *                                                  a metric a created Module declared (not an inert one)
 * gaugeset &lt;family|-&gt; instance=&lt;label&gt; group=&lt;group|-&gt;  a gauge set a created Module declared (not inert)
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
        Set<String> groups = new HashSet<String>();
        for (ModuleSlot slot : f.slots()) {
            for (ProbeGroupImpl g : slot.groups()) {
                if (groups.add(g.name())) {
                    lines.add("group " + g.name() + " optional=" + yesNo(g.optional()) + " enabled=" + yesNo(g.enabled()));
                }
            }
        }
        for (ModuleSlot slot : f.slots()) {
            for (MetricDeclaration d : slot.metrics()) {
                MetricDefinition def = d.definition();
                lines.add("metric " + def.kind().text() + " " + def.otelName() + " unit=" + def.unit()
                    + " zabbix=" + (def.zabbixFamily() != null ? def.zabbixFamily() : "-")
                    + " labels=" + String.join(",", def.labelAttrs())
                    + " group=" + (d.group() != null ? d.group() : "-"));
            }
        }
        for (ModuleSlot slot : f.slots()) {
            for (GaugeSetDeclaration d : slot.gaugeSets()) {
                lines.add("gaugeset " + (d.family() != null ? d.family() : "-") + " instance=" + d.instanceLabel()
                    + " group=" + (d.group() != null ? d.group() : "-"));
            }
        }
        for (SpyDefinition sdef : f.sdefs().values()) {
            String n = sdef.getName();
            if (sdef.getGroup() != null) {
                lines.add("sdef " + n + " group " + sdef.getGroup());
            }
            if (sdef.getGuard() != null) {
                lines.add("sdef " + n + " guard " + sdef.getGuard());
            }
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

    private static String yesNo(boolean b) {
        return b ? "yes" : "no";
    }

    /**
     * @param file    all lines of a golden file
     * @param written the lines an update would write
     * @return empty when both lists are equal; else their {@link #diff}, or, when only the order differs, one line
     *         naming the first line of the file that is out of place
     */
    public static List<String> goldenDiff(List<String> file, List<String> written) {
        List<String> out = diff(file, written);
        if (out.isEmpty()) {
            for (int i = 0; i < file.size(); i++) {
                if (!file.get(i).equals(written.get(i))) {
                    return Collections.singletonList("only the order differs from what an update writes, first at line "
                        + (i + 1) + ": " + file.get(i) + " (run the test with -Dmodules.golden.update=true)");
                }
            }
        }
        return out;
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
