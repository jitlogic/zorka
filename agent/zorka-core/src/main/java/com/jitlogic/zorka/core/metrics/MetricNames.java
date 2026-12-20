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

import java.util.HashMap;
import java.util.Map;

/**
 * The one naming function of declared metrics, used by every metric output: OTel name, unit and kind to the exported
 * name, after the OTel "Prometheus and OpenMetrics compatibility" rules. Prometheus uses separator {@code _} (and
 * turns {@code .} and every character outside {@code [A-Za-z0-9_]} into {@code _}); the other outputs use {@code .}.
 * Form: {@code <otelName>[sep<unit word>][sep total]}, then {@code [sep<sample suffix>]}.
 */
public final class MetricNames {

    /** Sample suffixes of a call metric (OTel histogram). */
    public static final String BUCKET = "bucket", COUNT = "count", SUM = "sum";

    /** Counter suffix. */
    public static final String TOTAL = "total";

    private static final Map<String, String> UNITS = new HashMap<String, String>();
    private static final Map<String, String> PER_UNITS = new HashMap<String, String>();

    static {
        String[] units = {
            "d", "days", "h", "hours", "min", "minutes", "s", "seconds", "ms", "milliseconds",
            "us", "microseconds", "ns", "nanoseconds",
            "By", "bytes", "KiBy", "kibibytes", "MiBy", "mebibytes", "GiBy", "gibibytes", "TiBy", "tibibytes",
            "KBy", "kilobytes", "MBy", "megabytes", "GBy", "gigabytes", "TBy", "terabytes",
            "m", "meters", "V", "volts", "A", "amperes", "J", "joules", "W", "watts", "g", "grams",
            "Cel", "celsius", "Hz", "hertz", "%", "percent"};
        for (int i = 0; i < units.length; i += 2) {
            UNITS.put(units[i], units[i + 1]);
        }
        String[] per = {"s", "second", "min", "minute", "h", "hour", "d", "day", "w", "week", "mo", "month",
            "y", "year"};
        for (int i = 0; i < per.length; i += 2) {
            PER_UNITS.put(per[i], per[i + 1]);
        }
    }

    private MetricNames() {
    }

    /**
     * @param sep {@code _} for Prometheus, {@code .} for the other outputs
     * @return the name of the metric: its histogram samples add a suffix ({@link #sample}); counters end with
     *         {@code total}
     */
    public static String base(String otelName, String unit, MetricKind kind, char sep) {
        StringBuilder sb = new StringBuilder(otelName.length() + 24);
        sb.append(sanitize(otelName, sep));
        String word = unitWord(unit, kind);
        if (word != null) {
            appendWord(sb, word, sep);
        }
        if (kind == MetricKind.COUNTER) {
            appendWord(sb, TOTAL, sep);
        }
        return sb.toString();
    }

    /** @return the base name with {@code sep + suffix}, or the base name for a null suffix */
    public static String sample(String base, String suffix, char sep) {
        return suffix != null ? base + sep + suffix : base;
    }

    /** @return the label name of an OTel attribute: {@code .} → {@code _} in Prometheus, unchanged otherwise */
    public static String label(String attr, char sep) {
        return sep == '.' ? attr : sanitize(attr, sep);
    }

    private static void appendWord(StringBuilder sb, String word, char sep) {
        int n = sb.length(), w = word.length();
        boolean present = n > w && sb.charAt(n - w - 1) == sep && sb.substring(n - w).equals(word);
        if (!present) {
            sb.append(sep).append(word);
        }
    }

    /** @return the unit word ({@code _} inside, as {@code bytes_per_second}), or null when none is appended */
    static String unitWord(String unit, MetricKind kind) {
        if (unit == null || unit.isEmpty()) {
            return null;
        }
        if ("1".equals(unit)) {
            return kind == MetricKind.GAUGE ? "ratio" : null;
        }
        int slash = unit.indexOf('/');
        if (slash >= 0) {
            String x = word(dropAnnotations(unit.substring(0, slash)), UNITS);
            String y = word(dropAnnotations(unit.substring(slash + 1)), PER_UNITS);
            if (y == null) {
                return x;
            }
            return x != null ? x + "_per_" + y : "per_" + y;
        }
        return word(dropAnnotations(unit), UNITS);
    }

    private static String word(String unit, Map<String, String> words) {
        if (unit.isEmpty()) {
            return null;
        }
        String w = words.get(unit);
        return w != null ? w : sanitize(unit, '_');
    }

    /** @return the unit without its {@code {…}} annotations */
    private static String dropAnnotations(String unit) {
        StringBuilder sb = new StringBuilder(unit.length());
        int depth = 0;
        for (int i = 0; i < unit.length(); i++) {
            char c = unit.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth = Math.max(0, depth - 1);
            } else if (depth == 0) {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    /** @return the text with {@code .} as {@code sep} and every other character outside {@code [A-Za-z0-9_]} as {@code _} */
    private static String sanitize(String s, char sep) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '.') {
                sb.append(sep);
            } else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }
}
