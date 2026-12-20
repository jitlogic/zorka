package com.jitlogic.zorka.instrument.test.support;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The naming rules of attributes, attribute values, prefixes and Trace Types, applied to golden file lines (see
 * {@link ProcessorShape}) against the names lists {@code names/otel.txt} and {@code names/zorka.txt}. Pure: it works on
 * lines and strings, so every rule can be tested with inline golden lines; {@code AttributeNamesUnitTest} feeds it the
 * real files.
 *
 * <p>What is extracted from a line is decided by {@link #EXTRACTORS}; a feature that renders more names into golden
 * files (metric declarations, say) adds a row. A finding is {@code <golden file>: <Probe or Module id>: <kind> <name>}.
 * An exemption (a Probe name in upper case, or a Module id) skips the findings of that Probe, or of the lines of that
 * Module that belong to no Probe.</p>
 */
public final class NameCheck {

    /** What a name is. */
    public enum Kind {
        /** An attribute name: in {@code [attributes]} of either list. */
        ATTRIBUTE("attribute"),
        /** A prefix of copied attributes: matches a {@code <key>} template of {@code [attributes]}. */
        PREFIX("prefix"),
        /** An {@code <attribute>=<value>} constant: in {@code [values]} of either list. */
        VALUE("value"),
        /** A Trace Type: one of the given Trace Types. */
        TRACE_TYPE("trace-type"),
        /** A metric name: in {@code [metrics]} of either list. */
        METRIC("metric"),
        /** A Zabbix key family of a declared metric: in {@code [zabbix]} of either list. */
        ZABBIX_FAMILY("zabbix family");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    /** One extracted name. */
    static final class Found {
        private final Kind kind;
        private final String name;

        Found(Kind kind, String name) {
            this.kind = kind;
            this.name = name;
        }
    }

    /** Takes the names out of one golden line. */
    interface Extractor {
        void extract(String line, List<Found> out);
    }

    /** The technology attributes whose constant values must be listed. */
    static final Set<String> TECHNOLOGY_ATTRS = new HashSet<String>(Arrays.asList(
        "db.system.name", "messaging.system", "rpc.system", "job.system", "breaker.system"));

    /** The sections of a names list, in file order. */
    static final List<String> SECTIONS = Collections.unmodifiableList(Arrays.asList(
        "attributes", "values", "metrics", "zabbix"));

    /** Section of a names list to the heading of its docs page section. */
    static final Map<String, String> DOC_HEADINGS = new LinkedHashMap<String, String>();

    private static final String DOC_TRACE_TYPES = "Trace Types";

    static {
        DOC_HEADINGS.put("attributes", "Attributes");
        DOC_HEADINGS.put("values", "Attribute values");
        DOC_HEADINGS.put("metrics", "Metrics");
        DOC_HEADINGS.put("zabbix", "Zabbix key families");
    }

    /**
     * The extraction rows, in the order their findings are produced. Each takes names out of a golden line. Names set
     * inside {@code custom} processors are invisible (a closure has no shape); that is accepted.
     */
    static final List<Extractor> EXTRACTORS = Collections.unmodifiableList(Arrays.asList(
        // attribute keys and constant technology values of TraceAttrProcessor{attrs={...}}
        new Extractor() {
            @Override
            public void extract(String line, List<Found> out) {
                traceAttrMaps(line, out);
            }
        },
        // attributes named by fields of TraceBeginProcessor and AsyncAttrProcessor
        regex(Kind.ATTRIBUTE, "TraceBeginProcessor\\{[^}]*?\\bcomponentAttr=\"([^\"]*)\""),
        regex(Kind.ATTRIBUTE, "TraceBeginProcessor\\{[^}]*?\\bthreadIdAttr=\"([^\"]*)\""),
        regex(Kind.ATTRIBUTE, "TraceBeginProcessor\\{[^}]*?\\bthreadNameAttr=\"([^\"]*)\""),
        regex(Kind.ATTRIBUTE, "AsyncAttrProcessor\\{[^}]*?\\battrName=\"([^\"]*)\""),
        // prefixes of copied attributes
        regex(Kind.PREFIX, "ProcAttrProcessor\\{.*?\\bprefix=(?:\"([^\"]*)\"|null\\b)"),
        regex(Kind.PREFIX, "AttrCopy\\{.*?\\bprefix=(?:\"([^\"]*)\"|null\\b)"),
        // Trace Types
        regex(Kind.TRACE_TYPE, "TraceBeginProcessor\\{[^}]*?\\btraceName=\"([^\"]*)\""),
        regex(Kind.TRACE_TYPE, "AsyncBeginProcessor\\{[^}]*?\\btraceType=\"([^\"]*)\""),
        regex(Kind.TRACE_TYPE, "ResumeProcessor\\{[^}]*?\\btraceType=\"([^\"]*)\""),
        // declared metrics: name, label attributes, Zabbix family
        new Extractor() {
            @Override
            public void extract(String line, List<Found> out) {
                metricLine(line, out);
            }
        },
        // declared gauge sets: Zabbix family, instance label
        new Extractor() {
            @Override
            public void extract(String line, List<Found> out) {
                gaugeSetLine(line, out);
            }
        }
    ));

    private static final Pattern PROBE = Pattern.compile("^sdef (\\S+) ");
    private static final Pattern VERSION = Pattern.compile("^#\\s*OpenTelemetry semantic conventions\\s+(\\S+)\\s*$");
    private static final Pattern ATTR_MAP_END = Pattern.compile("\\}, traceId=\"[^\"]*\", type=(\\d+)");
    private static final String ATTRS = "TraceAttrProcessor{attrs={";
    private static final Pattern METRIC_LINE =
        Pattern.compile("^metric \\S+ (\\S+) unit=\\S* zabbix=(\\S+) labels=(\\S*) group=\\S+$");
    private static final Pattern GAUGESET_LINE = Pattern.compile("^gaugeset (\\S+) instance=(\\S+) group=\\S+$");
    private static final Pattern BULLET = Pattern.compile("^\\*\\s+`([^`]+)`");

    private NameCheck() {
    }

    // ---------------------------------------------------------------------------------------------------- lists

    /** A parsed names list. */
    public static final class NamesList {
        private final String fileName;
        private final String version;
        private final Map<String, Set<String>> sections = new LinkedHashMap<String, Set<String>>();

        NamesList(String fileName, String version) {
            this.fileName = fileName;
            this.version = version;
            for (String s : SECTIONS) {
                sections.put(s, new LinkedHashSet<String>());
            }
        }

        /** @return the file name, for messages */
        public String fileName() {
            return fileName;
        }

        /** @return the semconv version of the header comment, or {@code null} */
        public String version() {
            return version;
        }

        /** @param section {@code attributes}, {@code values}, {@code metrics} or {@code zabbix} @return its entries */
        public Set<String> entries(String section) {
            Set<String> ret = sections.get(section);
            if (ret == null) {
                throw new IllegalArgumentException("no section " + section);
            }
            return Collections.unmodifiableSet(ret);
        }

        boolean has(String section, String entry) {
            return sections.get(section).contains(entry);
        }
    }

    /**
     * Parses a names list: {@code #} starts a comment, blank lines are ignored, {@code [section]} starts a section,
     * every other line is an entry. The version comes from a first line {@code # OpenTelemetry semantic conventions X}.
     *
     * @throws IllegalArgumentException with {@code file:line} for an unknown section or an entry before a section
     */
    public static NamesList parse(String fileName, List<String> lines) {
        String version = null;
        for (String l : lines) {
            Matcher m = VERSION.matcher(l.trim());
            if (m.matches()) {
                version = m.group(1);
                break;
            }
            if (!l.trim().isEmpty()) {
                break;
            }
        }
        NamesList ret = new NamesList(fileName, version);
        Set<String> current = null;
        int n = 0;
        for (String raw : lines) {
            n++;
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) {
                continue;
            }
            if (l.startsWith("[") && l.endsWith("]")) {
                String name = l.substring(1, l.length() - 1);
                if (!SECTIONS.contains(name)) {
                    throw new IllegalArgumentException(fileName + ":" + n + ": unknown section " + l);
                }
                current = ret.sections.get(name);
                continue;
            }
            if (current == null) {
                throw new IllegalArgumentException(fileName + ":" + n + ": entry before any section: " + l);
            }
            current.add(l);
        }
        return ret;
    }

    // ---------------------------------------------------------------------------------------------- extraction

    /** @return the names a golden line carries, in extractor order */
    static List<Found> extract(String line) {
        List<Found> out = new ArrayList<Found>();
        for (Extractor e : EXTRACTORS) {
            e.extract(line, out);
        }
        return out;
    }

    private static Extractor regex(final Kind kind, String pattern) {
        final Pattern p = Pattern.compile(pattern);
        return new Extractor() {
            @Override
            public void extract(String line, List<Found> out) {
                Matcher m = p.matcher(line);
                while (m.find()) {
                    String name = m.group(1);   // null: a null prefix, reported like an empty one
                    out.add(new Found(kind, name != null ? name : ""));
                }
            }
        };
    }

    /**
     * A {@code gaugeset <family|-> instance=<label> group=<group|->} line: a family other than {@code -} is a Zabbix
     * family, the instance label an attribute (its gauges have their own {@code metric} lines).
     */
    private static void gaugeSetLine(String line, List<Found> out) {
        Matcher m = GAUGESET_LINE.matcher(line);
        if (!m.matches()) {
            return;
        }
        out.add(new Found(Kind.ATTRIBUTE, m.group(2)));
        if (!"-".equals(m.group(1))) {
            out.add(new Found(Kind.ZABBIX_FAMILY, m.group(1)));
        }
    }

    /**
     * A {@code metric <kind> <otelName> unit=<unit> zabbix=<family|-> labels=<a,b> group=<group|->} line: the name is a
     * metric, each label an attribute, a family other than {@code -} a Zabbix family.
     */
    private static void metricLine(String line, List<Found> out) {
        Matcher m = METRIC_LINE.matcher(line);
        if (!m.matches()) {
            return;
        }
        out.add(new Found(Kind.METRIC, m.group(1)));
        for (String label : m.group(3).split(",")) {
            if (!label.isEmpty()) {
                out.add(new Found(Kind.ATTRIBUTE, label));
            }
        }
        if (!"-".equals(m.group(2))) {
            out.add(new Found(Kind.ZABBIX_FAMILY, m.group(2)));
        }
    }

    /**
     * Every {@code TraceAttrProcessor{attrs={"k"="v", ...}, traceId="..", type=N}}: keys are attributes; a constant
     * value (type 2: a format without {@code ${}) of a technology attribute is a value. Rendered strings are not
     * escaped, so a value is cut at the first quote followed by {@code \}} or {@code , "}.
     */
    private static void traceAttrMaps(String line, List<Found> out) {
        int from = 0;
        int at;
        while ((at = line.indexOf(ATTRS, from)) >= 0) {
            int p = at + ATTRS.length();
            List<String[]> entries = new ArrayList<String[]>();
            while (p < line.length() && line.charAt(p) != '}') {
                if (line.startsWith(", ", p)) {
                    p += 2;
                }
                if (p >= line.length() || line.charAt(p) != '"') {
                    break;
                }
                int ke = line.indexOf("\"=", p + 1);
                if (ke < 0) {
                    break;
                }
                String key = line.substring(p + 1, ke);
                p = ke + 2;
                String value;
                if (p < line.length() && line.charAt(p) == '"') {
                    int q = p + 1;
                    while (q < line.length()
                        && !(line.charAt(q) == '"' && (line.startsWith("\"}", q) || line.startsWith("\", \"", q)))) {
                        q++;
                    }
                    value = line.substring(p + 1, Math.min(q, line.length()));
                    p = q + 1;
                } else {
                    int q = p;
                    while (q < line.length() && line.charAt(q) != '}' && !line.startsWith(", ", q)) {
                        q++;
                    }
                    value = line.substring(p, q);
                    p = q;
                }
                entries.add(new String[]{key, value});
            }
            Matcher m = ATTR_MAP_END.matcher(line);
            m.region(Math.min(p, line.length()), line.length());
            int type = m.lookingAt() ? Integer.parseInt(m.group(1)) : -1;
            for (String[] e : entries) {
                out.add(new Found(Kind.ATTRIBUTE, e[0]));
                if (type == 2 && TECHNOLOGY_ATTRS.contains(e[0]) && !e[1].contains("${")) {
                    out.add(new Found(Kind.VALUE, e[0] + "=" + e[1]));
                }
            }
            from = Math.max(p, at + ATTRS.length());
        }
    }

    // ----------------------------------------------------------------------------------------------- the check

    /**
     * Checks golden lines against the lists.
     *
     * @param golden     golden file path (relative to the golden root, with {@code /}, e.g. {@code servers/wls.txt}) to its lines
     * @param otel       {@code otel.txt}
     * @param zorka      {@code zorka.txt}
     * @param exemptions exemption file name to its lines ({@code #} comments and blank lines are ignored)
     * @param traceTypes the allowed Trace Types
     * @return sorted, de-duplicated findings; empty when everything is listed
     */
    public static List<String> check(Map<String, List<String>> golden, NamesList otel, NamesList zorka,
                                     Map<String, List<String>> exemptions, Collection<String> traceTypes) {
        Set<String> findings = new TreeSet<String>();

        Set<String> probeExempt = new HashSet<String>();
        Set<String> moduleExempt = new HashSet<String>();
        Map<String, List<String>> entriesByFile = new TreeMap<String, List<String>>();
        for (Map.Entry<String, List<String>> e : exemptions.entrySet()) {
            List<String> entries = new ArrayList<String>();
            for (String raw : e.getValue()) {
                String l = raw.trim();
                if (l.isEmpty() || l.startsWith("#")) {
                    continue;
                }
                entries.add(l);
                (isProbeName(l) ? probeExempt : moduleExempt).add(l);
            }
            entriesByFile.put(e.getKey(), entries);
        }

        Set<String> seenProbes = new HashSet<String>();
        Set<String> seenModules = new HashSet<String>();
        for (Map.Entry<String, List<String>> g : new TreeMap<String, List<String>>(golden).entrySet()) {
            String file = g.getKey();
            String moduleId = file.endsWith(".txt") ? file.substring(0, file.length() - 4) : file;
            for (String line : g.getValue()) {
                Matcher pm = PROBE.matcher(line);
                String probe = pm.find() ? pm.group(1) : null;
                if (probe != null) {
                    seenProbes.add(probe);
                } else {
                    seenModules.add(moduleId);
                }
                if (probe != null ? probeExempt.contains(probe) : moduleExempt.contains(moduleId)) {
                    continue;
                }
                for (Found f : extract(line)) {
                    if (!listed(f, otel, zorka, traceTypes)) {
                        findings.add(file + ": " + (probe != null ? probe : moduleId) + ": " + describe(f));
                    }
                }
            }
        }

        for (Map.Entry<String, List<String>> e : entriesByFile.entrySet()) {
            for (String entry : e.getValue()) {
                if (!(isProbeName(entry) ? seenProbes : seenModules).contains(entry)) {
                    findings.add(e.getKey() + ": stale exemption " + entry);
                }
            }
        }

        for (String section : SECTIONS) {
            for (String entry : otel.entries(section)) {
                if (zorka.has(section, entry)) {
                    findings.add(otel.fileName() + "+" + zorka.fileName() + ": [" + section + "] " + entry
                        + " is in both lists");
                }
            }
        }
        return new ArrayList<String>(findings);
    }

    private static boolean isProbeName(String entry) {
        for (int i = 0; i < entry.length(); i++) {
            if (Character.isLowerCase(entry.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static String describe(Found f) {
        return f.kind.label() + " " + (f.kind == Kind.PREFIX ? "\"" + f.name + "\"" : f.name);
    }

    private static boolean listed(Found f, NamesList otel, NamesList zorka, Collection<String> traceTypes) {
        switch (f.kind) {
            case ATTRIBUTE:
                return otel.has("attributes", f.name) || zorka.has("attributes", f.name);
            case VALUE:
                return otel.has("values", f.name) || zorka.has("values", f.name);
            case TRACE_TYPE:
                return traceTypes.contains(f.name);
            case PREFIX:
                return templateFor(f.name, otel) || templateFor(f.name, zorka);
            case METRIC:
                return otel.has("metrics", f.name) || zorka.has("metrics", f.name);
            case ZABBIX_FAMILY:
                return otel.has("zabbix", f.name) || zorka.has("zabbix", f.name);
            default:
                throw new IllegalStateException(String.valueOf(f.kind));
        }
    }

    private static boolean templateFor(String prefix, NamesList list) {
        return !prefix.isEmpty() && list.has("attributes", prefix + "<key>");
    }

    // ------------------------------------------------------------------------------------------------ the docs

    /**
     * Checks the names page against {@code zorka.txt}: the sections {@code ## Attributes}, {@code ## Attribute values},
     * {@code ## Metrics}, {@code ## Zabbix key families} hold bullets {@code * `<entry>`: meaning} equal (as sets) to
     * the matching section of the list, {@code ## Trace Types} one per Trace Type, and the page names the semconv
     * version.
     *
     * @return sorted findings; empty when the page is consistent
     */
    public static List<String> checkDocs(List<String> namesMd, NamesList zorka, Collection<String> traceTypes,
                                         String semconvVersion) {
        Map<String, Set<String>> bullets = new LinkedHashMap<String, Set<String>>();
        String heading = null;
        boolean versionNamed = false;
        for (String line : namesMd) {
            if (semconvVersion != null && line.contains(semconvVersion)) {
                versionNamed = true;
            }
            if (line.startsWith("## ")) {
                heading = line.substring(3).trim();
                bullets.put(heading, new LinkedHashSet<String>());
                continue;
            }
            Matcher m = BULLET.matcher(line);
            if (heading != null && m.find()) {
                bullets.get(heading).add(m.group(1));
            }
        }

        Set<String> findings = new TreeSet<String>();
        for (Map.Entry<String, String> h : DOC_HEADINGS.entrySet()) {
            compare("## " + h.getValue(), bullets.get(h.getValue()), zorka.entries(h.getKey()), findings);
        }
        compare("## " + DOC_TRACE_TYPES, bullets.get(DOC_TRACE_TYPES), new LinkedHashSet<String>(traceTypes),
            findings);
        if (semconvVersion == null) {
            findings.add("names.md: no semconv version to compare with");
        } else if (!versionNamed) {
            findings.add("names.md: does not name the semconv version " + semconvVersion);
        }
        return new ArrayList<String>(findings);
    }

    private static void compare(String heading, Set<String> onPage, Set<String> expected, Set<String> findings) {
        if (onPage == null) {
            findings.add("names.md: no section " + heading);
            return;
        }
        for (String e : expected) {
            if (!onPage.contains(e)) {
                findings.add("names.md: " + heading + ": missing " + e);
            }
        }
        for (String e : onPage) {
            if (!expected.contains(e)) {
                findings.add("names.md: " + heading + ": extra " + e);
            }
        }
    }
}
