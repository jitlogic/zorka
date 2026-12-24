package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyQuery;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.metrics.FamilyKeys;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

/** The bundled Zabbix 7.0 templates only call Zabbix Keys that exist, and every Zabbix family has its file. */
public class ZabbixTemplateKeysUnitTest {

    /** Keys of the fixture templates. */
    public static class Keys {
        @ZabbixKey("test.two")
        public String two(String a, String b) {
            return a + b;
        }

        @ZabbixKey("test.none")
        public String none() {
            return "";
        }
    }

    private static final File TEMPLATES = new File("../zorka-dist/src/templates/zabbix7");

    /** Templates over core keys only ({@code zorka.jmx}, {@code zabbix.discovery}): no family and no Module key. */
    private static final Set<String> NO_KEYS = new HashSet<String>(Arrays.asList("zorka_jvm.yaml",
        "zorka_apache-tomcat.yaml"));

    private static final String[] CALL_STATS = {"calls", "errors", "time", "max", "avg1", "avg5", "avg15", "threads"};

    /**
     * Shared families: declared by several Modules or Probe Groups, owned by one template file
     * ({@code zorka_<owner>.yaml}) whoever declares them.
     */
    static final Map<String, String> SHARED_FAMILIES = new TreeMap<String, String>();

    static {
        for (String f : new String[]{"db.client", "db.client.returned_rows", "db.client.connection",
            "db.client.connection.idle", "db.client.connection.timeouts", "db.client.connection.wait"}) {
            SHARED_FAMILIES.put(f, "db");
        }
        for (String f : new String[]{"messaging.client", "messaging.process", "messaging.sent", "messaging.consumed"}) {
            SHARED_FAMILIES.put(f, "messaging");
        }
    }

    /**
     * Families whose one label has a fixed, small value set: a template lists one item per value instead of a discovery
     * rule with prototypes.
     */
    static final Map<String, String[]> STATIC_FAMILIES = new TreeMap<String, String[]>();

    static {
        STATIC_FAMILIES.put("logging.events", new String[]{"fatal", "error", "warn", "info", "debug", "trace"});
    }

    /**
     * Families whose last label has a fixed, small value set and whose other labels are those of another family: their
     * prototypes, one per value, are in the discovery rule of that family (the first element).
     */
    static final Map<String, String[]> JOINED_FAMILIES = new TreeMap<String, String[]>();

    static {
        JOINED_FAMILIES.put("job.step.items",
            new String[]{"job.step.duration", "read", "written", "filtered", "skipped"});
    }

    /** Every key of the bundled templates resolves with all built-in Modules (and optional Probe Groups) created. */
    @Test
    public void bundledTemplatesResolve() {
        InstrumentFixture f = allModules();
        try {
            List<TemplateKeyChecker.Failure> failures = TemplateKeyChecker.check(TEMPLATES,
                f.agent().getZabbixKeyRegistry());
            assertEquals("Template keys that do not resolve:\n" + join(strings(failures)), 0, failures.size());
        } finally {
            f.close();
        }
    }

    /**
     * Each Zabbix family of the golden files has, in both templates of its owner's file, its totals items and, when
     * it has labels, its discovery rule with one prototype per stat (a prototype key needs a macro), or for a family of
     * {@code STATIC_FAMILIES} one item per stat and value instead of the rule, or for a family of {@code JOINED_FAMILIES} one prototype per stat
     * and value in the rule of the other family; every file but those of {@code NO_KEYS}
     * holds a family or Module key.
     */
    @Test
    public void everyZabbixFamilyHasItsFile() throws Exception {
        Map<String, Family> families = families(CatalogRuns.goldenRoot());
        List<String> problems = new ArrayList<String>();
        Set<String> familyFiles = new TreeSet<String>();
        for (Family fam : families.values()) {
            String file = TemplateKeyChecker.PREFIX + fam.owner().replace('.', '_') + TemplateKeyChecker.SUFFIX;
            familyFiles.add(file);
            File path = new File(TEMPLATES, file);
            if (!path.isFile()) {
                problems.add(file + ": missing (family " + fam.name + ")");
                continue;
            }
            for (Map<?, ?> t : TemplateKeyChecker.templates(TemplateKeyChecker.load(path))) {
                checkFamily(file + ": " + t.get("template") + ": ", t, fam, problems);
            }
        }

        InstrumentFixture f = allModules();
        try {
            ZabbixKeyRegistry keys = f.agent().getZabbixKeyRegistry();
            for (File file : TemplateKeyChecker.files(TEMPLATES)) {
                if (NO_KEYS.contains(file.getName()) || familyFiles.contains(file.getName())) {
                    continue;
                }
                if (!hasModuleKey(TemplateKeyChecker.load(file), keys)) {
                    problems.add(file.getName() + ": neither a family nor a Module key");
                }
            }
        } finally {
            f.close();
        }
        assertEquals(join(problems), 0, problems.size());
    }

    private static void checkFamily(String where, Map<?, ?> template, Family fam, List<String> problems) {
        Set<String> items = new HashSet<String>();
        for (Map<?, ?> item : list(template.get("items"))) {
            items.add(String.valueOf(item.get("key")));
        }
        String[] values = STATIC_FAMILIES.get(fam.name);
        if (values != null) {
            for (String stat : fam.stats()) {
                checkItem(where, items, fam.name + "." + stat + "[]", problems);
                for (String value : values) {
                    checkItem(where, items, fam.name + "." + stat + "[" + value + "]", problems);
                }
            }
            return;
        }
        String[] joined = JOINED_FAMILIES.get(fam.name);
        String ruleKey = (joined != null ? joined[0] : fam.name) + ".discovery[]";
        Map<?, ?> rule = null;
        for (Map<?, ?> r : list(template.get("discovery_rules"))) {
            if (ruleKey.equals(r.get("key"))) {
                rule = r;
            }
        }
        Set<String> prototypes = new HashSet<String>();
        if (rule == null) {
            if (fam.labels.length > 0) {
                problems.add(where + ruleKey + ": no such discovery rule");
            }
        } else {
            for (Map<?, ?> p : list(rule.get("item_prototypes"))) {
                prototypes.add(String.valueOf(p.get("key")));
            }
        }
        String[] macros = FamilyKeys.macros(fam.labels);
        List<String> args = new ArrayList<String>();
        if (joined == null) {
            args.add(join(macros, ","));
        } else {
            for (String value : Arrays.copyOfRange(joined, 1, joined.length)) {
                macros[macros.length - 1] = value;
                args.add(join(macros, ","));
            }
        }
        for (String stat : fam.stats()) {
            checkItem(where, items, fam.name + "." + stat + "[]", problems);
            for (String a : args) {
                String proto = fam.name + "." + stat + "[" + a + "]";
                if (fam.labels.length > 0 && rule != null && !prototypes.contains(proto)) {
                    problems.add(where + proto + ": no such item prototype");
                }
            }
        }
    }

    private static void checkItem(String where, Set<String> items, String key, List<String> problems) {
        if (!items.contains(key)) {
            problems.add(where + key + ": no such item");
        }
    }

    /** @return whether a template of the file has an agent entity whose key a Module registers */
    private static boolean hasModuleKey(Map<?, ?> export, ZabbixKeyRegistry keys) throws Exception {
        for (Map<?, ?> t : TemplateKeyChecker.templates(export)) {
            for (TemplateKeyChecker.Entity e : TemplateKeyChecker.entities(t)) {
                ZabbixKeyInfo info = e.agent() ? keys.lookup(ZabbixKeyQuery.parse(e.key, null).name()) : null;
                if (info != null && !ZabbixKeyRegistry.CORE.equals(info.owner())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A Zabbix family of a golden {@code metric} line, with the Modules that declare it. */
    static final class Family {
        final String name;
        final String kind;
        final String[] labels;
        final Set<String> groups = new TreeSet<String>();
        final Set<String> modules = new TreeSet<String>();

        Family(String name, String kind, String[] labels) {
            this.name = name;
            this.kind = kind;
            this.labels = labels;
        }

        /**
         * The owner of a shared family ({@link #SHARED_FAMILIES}), else the Probe Group (alphabetically first) or,
         * without one, the first declaring Module ({@code /} as {@code -}).
         */
        String owner() {
            String shared = SHARED_FAMILIES.get(name);
            if (shared != null) {
                return shared;
            }
            return groups.isEmpty() ? modules.iterator().next().replace('/', '-') : groups.iterator().next();
        }

        String[] stats() {
            if ("call".equals(kind)) {
                return CALL_STATS;
            }
            return new String[]{"counter".equals(kind) ? "count" : "value"};
        }
    }

    /**
     * The families of the golden files: a Module declares a family when its file has the {@code metric} line and none
     * of the Modules on its {@code requires} lines has the same line.
     */
    static Map<String, Family> families(File root) throws IOException {
        Map<String, List<String>> metrics = new TreeMap<String, List<String>>();
        Map<String, List<String>> requires = new TreeMap<String, List<String>>();
        readGolden(root, "", metrics, requires);
        Map<String, Family> ret = new TreeMap<String, Family>();
        for (Map.Entry<String, List<String>> e : metrics.entrySet()) {
            Set<String> inherited = new HashSet<String>();
            for (String r : requires.get(e.getKey())) {
                if (metrics.containsKey(r)) {
                    inherited.addAll(metrics.get(r));
                }
            }
            for (String line : e.getValue()) {
                if (inherited.contains(line)) {
                    continue;
                }
                Map<String, String> kv = new HashMap<String, String>();
                String[] parts = line.split(" ");
                for (int i = 3; i < parts.length; i++) {
                    int eq = parts[i].indexOf('=');
                    if (eq > 0) {
                        kv.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
                    }
                }
                String name = kv.get("zabbix");
                if (name == null || "-".equals(name)) {
                    continue;
                }
                Family fam = ret.get(name);
                if (fam == null) {
                    String labels = kv.get("labels");
                    fam = new Family(name, parts[1], labels == null || labels.isEmpty() || "-".equals(labels) ? new String[0]
                        : labels.split(","));
                    ret.put(name, fam);
                }
                fam.modules.add(e.getKey());
                String group = kv.get("group");
                if (group != null && !"-".equals(group)) {
                    fam.groups.add(group);
                }
            }
        }
        return ret;
    }

    private static void readGolden(File dir, String prefix, Map<String, List<String>> metrics,
                                   Map<String, List<String>> requires) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            throw new IOException("Cannot list " + dir);
        }
        for (File f : files) {
            if (f.isDirectory()) {
                readGolden(f, prefix + f.getName() + "/", metrics, requires);
            } else if (f.getName().endsWith(".txt")) {
                String id = prefix + f.getName().substring(0, f.getName().length() - 4);
                List<String> m = new ArrayList<String>();
                List<String> r = new ArrayList<String>();
                BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                try {
                    for (String l = in.readLine(); l != null; l = in.readLine()) {
                        if (l.startsWith("metric ")) {
                            m.add(l.trim());
                        } else if (l.startsWith("requires ")) {
                            r.add(l.substring("requires ".length()).trim());
                        }
                    }
                } finally {
                    in.close();
                }
                metrics.put(id, m);
                requires.put(id, r);
            }
        }
    }

    /** All built-in Modules created, optional Probe Groups on. */
    private static InstrumentFixture allModules() {
        List<String> ids = new ArrayList<String>();
        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            ids.add(e.id());
        }
        InstrumentFixture f = InstrumentFixture.builder().modules(ids.toArray(new String[0])).tracer(true)
            .prop("instrument.optional", "yes").start();
        List<String> missing = new ArrayList<String>(ids);
        missing.removeAll(f.createdModules());
        if (!missing.isEmpty()) {
            f.close();
            assertEquals("Modules not created", "[]", missing.toString());
        }
        return f;
    }

    private static List<Map<?, ?>> list(Object o) {
        List<Map<?, ?>> ret = new ArrayList<Map<?, ?>>();
        if (o instanceof List) {
            for (Object x : (List<?>) o) {
                if (x instanceof Map) {
                    ret.add((Map<?, ?>) x);
                }
            }
        }
        return ret;
    }

    private static String join(String[] parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(sb.length() > 0 ? sep : "").append(p);
        }
        return sb.toString();
    }

    @Test
    public void checkerFindsBrokenTemplates() {
        ZabbixKeyRegistry keys = new ZabbixKeyRegistry();
        keys.registerCore(new Keys());

        List<TemplateKeyChecker.Failure> failures = TemplateKeyChecker.check(
            new File("src/test/resources/zabbix-templates"), keys);

        assertEquals(Arrays.asList(
            "zorka_other.yaml: -: -: version 6.0, expected 7.0",
            "zorka_other.yaml: -: -: expected templates \"Zorka other\" and \"Zorka other active\","
                + " found [Zorka another, Zorka another active]",
            "zorka_test.yaml: Zorka test: test.unknown[a]: unknown key",
            "zorka_test.yaml: Zorka test: test.two[a]: wrong number of arguments: 1 (key takes 2)",
            "zorka_test.yaml: Zorka test: test.two[c,d]: ZABBIX_ACTIVE in the passive template",
            "zorka_test.yaml: Zorka test: test.two[e,f]: bad uuid 0123456789abcdef0123456789abcdef",
            "zorka_test.yaml: Zorka test active: test.none: duplicate uuid 10000000000040008000000000000002",
            "zorka_test.yaml: Zorka test active: test.unknown[a]: unknown key",
            "zorka_test.yaml: Zorka test active: test.two[a]: wrong number of arguments: 1 (key takes 2)",
            "zorka_test.yaml: Zorka test: test.two[e,f]: not in Zorka test active",
            "zorka_test.yaml: Zorka test active: test.two[g,h]: not in Zorka test"),
            strings(failures));
    }

    @Test(expected = IllegalArgumentException.class)
    public void missingDirectoryFails() {
        TemplateKeyChecker.check(new File("no-such-directory"), new ZabbixKeyRegistry());
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private static List<String> strings(List<TemplateKeyChecker.Failure> failures) {
        List<String> ret = new ArrayList<String>();
        for (TemplateKeyChecker.Failure f : failures) {
            ret.add(f.toString());
        }
        return ret;
    }
}
