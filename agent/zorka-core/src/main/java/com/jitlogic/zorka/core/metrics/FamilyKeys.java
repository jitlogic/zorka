/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.metrics;

import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyFunction;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.perfmon.AvgRateCounter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zabbix family keys of declared metrics: {@code <family>.<stat>[<label values>]} and {@code <family>.discovery},
 * registered when a metric with an accepted family enters the store and removed when it leaves.
 *
 * <p>Arguments are label values in the order of the definition's label attributes, leaving out a label attribute named
 * {@code error.type} ({@link MetricCollector#ERROR_TYPE_ATTR}, of any metric kind: it is folded like the error type of
 * a call metric, so the values of its series are summed and it is no LLD macro); a missing or empty argument
 * matches any value; the values of matched series are summed (maximum for {@code .max}). Stats: call metric
 * {@code calls, errors, time} (ms), {@code max} (ms, last interval), {@code avg1, avg5, avg15} (ms per call),
 * {@code threads} (in-flight peak of the last interval); counter {@code count}; gauge {@code value}.</p>
 *
 * <p>Called by the store with its lock held: never calls the store or the agent back.</p>
 */
public final class FamilyKeys implements MetricListener {

    private static final double NANOS_PER_MS = 1000000.0;

    private final ZabbixKeyRegistry registry;
    /** Keys registered per metric (guarded by this). */
    private final Map<StoredMetric<?>, List<ZabbixKeyInfo>> keys = new HashMap<StoredMetric<?>, List<ZabbixKeyInfo>>();

    public FamilyKeys(ZabbixKeyRegistry registry) {
        this.registry = registry;
    }

    @Override
    public synchronized void metricAdded(StoredMetric<?> metric) {
        MetricDefinition def = metric.definition();
        String family = def.zabbixFamily();
        if (family == null || !metric.familyAccepted()) {
            return;
        }
        Extension ext = metric.owner();
        String owner = "metric " + def.otelName();
        if (!registry.checkPrefix(ext, owner, family)) {
            return;
        }
        List<ZabbixKeyInfo> registered = new ArrayList<ZabbixKeyInfo>();
        for (Map.Entry<String, ZabbixKeyFunction> e : functions(metric).entrySet()) {
            String stat = e.getKey();
            int maxArgs = "threads".equals(stat) || "discovery".equals(stat) ? -1 : keyPositions(def.labelAttrs()).length;
            ZabbixKeyInfo info = registry.register(ext, owner, family + "." + stat, e.getValue(), maxArgs);
            if (info != null) {
                registered.add(info);
            }
        }
        keys.put(metric, registered);
    }

    @Override
    public synchronized void metricRemoved(StoredMetric<?> metric) {
        List<ZabbixKeyInfo> registered = keys.remove(metric);
        if (registered != null) {
            for (ZabbixKeyInfo info : registered) {
                registry.remove(info);
            }
        }
    }

    /** @return the indices of the label attributes that are key arguments: all but {@code error.type} */
    private static int[] keyPositions(String[] attrs) {
        int[] pos = new int[attrs.length];
        int n = 0;
        for (int i = 0; i < attrs.length; i++) {
            if (!MetricCollector.ERROR_TYPE_ATTR.equals(attrs[i])) {
                pos[n++] = i;
            }
        }
        return n == pos.length ? pos : Arrays.copyOf(pos, n);
    }

    private static String[] keyAttrs(String[] attrs) {
        int[] pos = keyPositions(attrs);
        String[] key = new String[pos.length];
        for (int i = 0; i < pos.length; i++) {
            key[i] = attrs[pos[i]];
        }
        return key;
    }

    /** @return the key functions of a metric by stat name, in a stable order */
    private static Map<String, ZabbixKeyFunction> functions(StoredMetric<?> metric) {
        final int[] pos = keyPositions(metric.definition().labelAttrs());
        Map<String, ZabbixKeyFunction> fns = new LinkedHashMap<String, ZabbixKeyFunction>();
        if (metric instanceof StoredCall) {
            final StoredCall call = (StoredCall) metric;
            fns.put("calls", args -> callTotals(call, pos, args).count);
            fns.put("errors", args -> callTotals(call, pos, args).errors);
            fns.put("time", args -> (long) (callTotals(call, pos, args).sumNanos / NANOS_PER_MS));
            fns.put("max", args -> maxMs(call, pos, args));
            fns.put("avg1", new Avg(call, pos, AvgRateCounter.AVG1));
            fns.put("avg5", new Avg(call, pos, AvgRateCounter.AVG5));
            fns.put("avg15", new Avg(call, pos, AvgRateCounter.AVG15));
            fns.put("threads", args -> call.lastIntervalPeak());
        } else if (metric instanceof StoredCounter) {
            final StoredCounter counter = (StoredCounter) metric;
            fns.put("count", args -> {
                long sum = 0;
                for (Series<CounterCell> s : counter.series()) {
                    if (matches(s, pos, args)) {
                        sum += s.cell().value();
                    }
                }
                return sum;
            });
        } else if (metric instanceof StoredGauge) {
            final StoredGauge gauge = (StoredGauge) metric;
            fns.put("value", args -> {
                Double sum = null;
                for (Series<GaugeCell> s : gauge.series()) {
                    if (matches(s, pos, args)) {
                        sum = (sum != null ? sum : 0.0) + s.cell().value();
                    }
                }
                return sum;
            });
        }
        final String[] macros = macros(metric.definition().labelAttrs());
        fns.put("discovery", args -> discovery(metric, pos, macros));
        return fns;
    }

    /**
     * @return true when every non-empty argument equals the series' label value at its key position
     *         ({@code pos[i]}); the overflow series matches only when every argument is empty (so that totals stay
     *         complete)
     */
    static boolean matches(Series<?> s, int[] pos, String[] args) {
        String[] labels = s.labelValues();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a == null || a.isEmpty()) {
                continue;
            }
            if (s.overflow() || i >= pos.length || pos[i] >= labels.length || !a.equals(labels[pos[i]])) {
                return false;
            }
        }
        return true;
    }

    /** Totals over the series of a call metric that match the arguments; the sum is a double, as it may pass Long.MAX_VALUE. */
    private static final class CallTotals {
        long count, errors, matched;
        double sumNanos;
    }

    private static CallTotals callTotals(StoredCall call, int[] pos, String[] args) {
        CallTotals t = new CallTotals();
        for (Series<CallCell> s : call.series()) {
            if (matches(s, pos, args)) {
                t.matched++;
                long n = s.cell().count();
                t.count += n;
                t.sumNanos += s.cell().sumNanos();
                if (s.errorType() != null) {
                    t.errors += n;
                }
            }
        }
        return t;
    }

    private static double maxMs(StoredCall call, int[] pos, String[] args) {
        long max = 0;
        for (Series<CallCell> s : call.series()) {
            if (matches(s, pos, args)) {
                max = Math.max(max, s.cell().lastMax());
            }
        }
        return max / NANOS_PER_MS;
    }

    /**
     * Average call time (ms) over a sliding window, one window per set of arguments that matches a series; fed on each
     * read. The value is measured from the oldest read within the horizon, or from the previous read when that one is
     * older than the horizon, so every read after the first has a value however far apart the reads are.
     */
    private static final class Avg implements ZabbixKeyFunction {

        private final StoredCall call;
        private final int[] pos;
        private final long horizon;
        private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<String, Window>();

        Avg(StoredCall call, int[] pos, long horizon) {
            this.call = call;
            this.pos = pos;
            this.horizon = horizon;
        }

        @Override
        public Object get(String... args) {
            String tag = tag(args, pos.length);
            Window w = windows.get(tag);
            if (w == null) {
                if (callTotals(call, pos, args).matched == 0) {
                    return null;
                }
                Window fresh = new Window();
                w = windows.putIfAbsent(tag, fresh);
                if (w == null) {
                    w = fresh;
                }
            }
            synchronized (w) {
                CallTotals t = callTotals(call, pos, args);
                if (t.matched == 0) {
                    return null;
                }
                long now = ZorkaUtil.getInstance().currentTimeMillis();
                w.samples.addLast(new double[] { now, t.count, t.sumNanos });
                long oldest = now - horizon;
                while (w.samples.size() > 2 && (long) w.samples.getFirst()[0] < oldest) {
                    w.samples.removeFirst();
                }
                if (w.samples.size() < 2) {
                    return null;
                }
                double[] first = w.samples.getFirst();
                long calls = t.count - (long) first[1];
                double nanos = t.sumNanos - first[2];
                return calls != 0 ? nanos / NANOS_PER_MS / calls : 0.0;
            }
        }

        /** Reads of one set of arguments: {timeMillis, count, sumNanos}, oldest first. */
        private static final class Window {
            final LinkedList<double[]> samples = new LinkedList<double[]>();
        }

        /** @return the arguments with a missing one written as empty, so equal queries share a window */
        private static String tag(String[] args, int labels) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.max(labels, args.length); i++) {
                if (i > 0) {
                    sb.append('\u0000');
                }
                if (i < args.length && args[i] != null) {
                    sb.append(args[i]);
                }
            }
            return sb.toString();
        }
    }

    /** @return Zabbix LLD JSON with one row per distinct label set (error types folded, overflow left out) */
    private static String discovery(StoredMetric<?> metric, int[] pos, String[] macros) {
        Set<List<String>> seen = new LinkedHashSet<List<String>>();
        for (Series<?> s : metric.series()) {
            if (!s.overflow()) {
                List<String> row = new ArrayList<String>(macros.length);
                String[] labels = s.labelValues();
                for (int i = 0; i < macros.length; i++) {
                    row.add(pos[i] < labels.length && labels[pos[i]] != null ? labels[pos[i]] : "");
                }
                seen.add(row);
            }
        }
        List<Map<String, Object>> data = new ArrayList<Map<String, Object>>();
        for (List<String> row : seen) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            for (int i = 0; i < macros.length; i++) {
                m.put(macros[i], row.get(i));
            }
            data.add(m);
        }
        return new JSONWriter().write(Collections.singletonMap("data", data));
    }

    /**
     * @return LLD macro names of the label attributes but {@code error.type}: {@code {#X}}, X the last dot-separated segment upper-cased with
     *         every character outside {@code [A-Z0-9]} as {@code _}; the whole attribute name for every label when two
     *         labels share a macro that way
     */
    public static String[] macros(String[] allAttrs) {
        String[] attrs = keyAttrs(allAttrs);
        String[] macros = new String[attrs.length];
        Set<String> unique = new HashSet<String>();
        boolean clash = false;
        for (int i = 0; i < attrs.length; i++) {
            macros[i] = macro(attrs[i].substring(attrs[i].lastIndexOf('.') + 1));
            clash |= !unique.add(macros[i]);
        }
        if (clash) {
            for (int i = 0; i < attrs.length; i++) {
                macros[i] = macro(attrs[i]);
            }
        }
        return macros;
    }

    private static String macro(String name) {
        String up = name.toUpperCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder("{#");
        for (int i = 0; i < up.length(); i++) {
            char c = up.charAt(i);
            sb.append((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ? c : '_');
        }
        return sb.append('}').toString();
    }
}
