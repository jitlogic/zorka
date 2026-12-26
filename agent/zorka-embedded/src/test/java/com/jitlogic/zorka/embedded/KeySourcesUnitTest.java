/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.*;

/**
 * Keeps the lists of {@link KeyMapping} complete: scans {@code agent/ * /src/main/java} and
 * {@code shared/ * /src/main/java}, without this module, for literals with the prefix {@code zorka.} (closed list) and
 * for the keys that getters read ({@code known-keys.txt}).
 */
public class KeySourcesUnitTest {

    /** Literals that begin with {@code zorka.} and are no keys of the configuration. */
    private static final Set<String> NO_KEYS = set(
            // Zabbix Keys (zorka.version is both a Zabbix Key and a key)
            "zorka.jmx", "zorka.rate", "zorka.reload", "zorka.extensions",
            // attributes of traces and spans
            "zorka.links", "zorka.links.dropped", "zorka.tag", "zorka.tag.duration", "zorka.tag.group",
            "zorka.call.arg.", "zorka.call.result", "zorka.db.async.outcome", "zorka.http.async.outcome",
            // a name in MetricsModule, two file names and a system property
            "zorka.stats", "zorka.log", "zorka.properties", "zorka.tracer.full.trace");

    /**
     * {@code zorka.http} is read as a map, by {@code HttpService} and {@code TlsContextBuilder}: the names below it,
     * where the scan cannot see the prefix.
     */
    private static final List<String> HTTP_MAP = Arrays.asList(
            "addr", "port", "tls", "keystore", "keystore.pass", "keystore.type",
            "truststore", "truststore.pass", "truststore.type");

    /** Classes that read a map below a prefix: the keys they read are relative to each of these prefixes. */
    private static final Map<String, List<String>> RELATIVE = relative();

    private static Map<String, List<String>> relative() {
        Map<String, List<String>> map = new HashMap<String, List<String>>();
        map.put("ZicoOutput", Arrays.asList("tracer.net."));
        map.put("HttpClient", Arrays.asList("tracer.net."));
        map.put("HttpTextOutput",
                Arrays.asList("influxdb.", "opentsdb.", "prometheus.push.", "tracer.output.zipkin."));
        map.put("TcpTextOutput", Arrays.asList("graphite."));
        map.put("AbstractMetricPushOutput",
                Arrays.asList("influxdb.", "opentsdb.", "graphite.", "prometheus.", "prometheus.push."));
        map.put("HttpService", Arrays.asList("zorka.http."));
        return map;
    }

    /** String and character literals are matched too, so that a slash in them is not taken for a comment. */
    private static final Pattern TOKEN = Pattern.compile(
            "\"[^\"\\\\\n]*(?:\\\\.[^\"\\\\\n]*)*\"|'(?:\\\\.[^'\n]*|[^'\\\\\n])'|/\\*.*?\\*/|//[^\n]*",
            Pattern.DOTALL);

    private static final Pattern PREFIXED = Pattern.compile("zorka\\.[a-z0-9.]+");

    private static final Pattern CONSTANT = Pattern.compile("String\\s+([A-Z_0-9]+)\\s*=\\s*\"([^\"]*)\"");

    private static final String ARGUMENT =
            "((?:\"[^\"]*\"|[A-Za-z_.0-9]+)(?:\\s*\\+\\s*(?:\"[^\"]*\"|[\\w.()]+))*)";

    /** A getter of a configuration, or of anything else with a method of such a name. */
    private static final Pattern GETTER = Pattern.compile("\\b(\\w+)(?:\\(\\))?\\s*\\.\\s*(boolCfg|stringCfg|intCfg"
            + "|longCfg|kiloCfg|listCfg|mapCfg|hasCfg|get|bool|string|intValue|longValue|kilo|list|set|map|has"
            + "|matcher|obsolete)\\(\\s*" + ARGUMENT);

    /** {@code ModuleConfig.matcher} reads two keys, the only getter that does; {@link #GETTER} finds the first. */
    private static final Pattern MATCHER_EXCLUDES = Pattern.compile(
            "\\b(\\w+)(?:\\(\\))?\\s*\\.\\s*matcher\\(\\s*" + ARGUMENT + "\\s*,\\s*" + ARGUMENT);

    private static final Pattern OWN_GETTER = Pattern.compile(
            "(?<![\\w.])(boolCfg|stringCfg|intCfg|longCfg|kiloCfg|listCfg|mapCfg|hasCfg)\\(\\s*" + ARGUMENT);

    /** Names that {@link #GETTER} finds only on a receiver that names a configuration. */
    private static final Set<String> COMMON_NAMES = set("get", "bool", "string", "intValue", "longValue", "kilo",
            "list", "set", "map", "has", "matcher", "obsolete");

    private static final Pattern CONFIGURATION = Pattern.compile("(?i)cfg|conf");

    /**
     * @param sources    path to source text
     * @param closedList the keys with the prefix
     * @param exceptions names with the prefix that are no Agent keys
     * @param noKeys     literals with the prefix that are no keys
     * @param known      the keys that have an environment variable
     * @return what is missing on a list, and what a list has and the sources lack
     */
    static List<String> violations(Map<String, String> sources, Set<String> closedList, Set<String> exceptions,
                                   Set<String> noKeys, Set<String> known) {
        List<String> ret = new ArrayList<String>();
        Map<String, String> code = new TreeMap<String, String>();
        Map<String, String> constants = new HashMap<String, String>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            code.put(e.getKey(), withoutComments(e.getValue()));
        }
        for (Map.Entry<String, String> e : code.entrySet()) {
            Matcher m = CONSTANT.matcher(e.getValue());
            while (m.find()) {
                constants.put(className(e.getKey()) + "." + m.group(1), m.group(2));
                if (!constants.containsKey(m.group(1))) {
                    constants.put(m.group(1), m.group(2));
                }
            }
        }

        Set<String> found = new HashSet<String>();
        for (String name : HTTP_MAP) {
            found.add("zorka.http." + name);
        }
        for (Map.Entry<String, String> e : code.entrySet()) {
            String path = e.getKey(), src = e.getValue();
            for (String literal : literals(src)) {
                found.add(literal);
                if (PREFIXED.matcher(literal).matches() && !closedList.contains(literal)
                        && !exceptions.contains(literal) && !noKeys.contains(literal)
                        && !literal.startsWith(KeyMapping.HTTPS_PREFIX)) {
                    ret.add(path + ": literal " + literal + " is on no list");
                }
            }
            for (String key : keysRead(className(path), src, constants)) {
                found.add(key);
                if (!key.endsWith(".*") && !known.contains(key) && !exceptions.contains(key)
                        && !"include".equals(key)) {
                    ret.add(path + ": key " + key + " is read and missing in known-keys.txt");
                }
            }
        }

        for (String name : new TreeSet<String>(closedList)) {
            if (!found.contains(name)) {
                ret.add("closed list: no source has " + name);
            }
        }
        for (String name : new TreeSet<String>(noKeys)) {
            if (!found.contains(name)) {
                ret.add("list of no keys: no source has " + name);
            }
        }
        return ret;
    }

    /** The keys that the getter calls of one class name as a literal or a constant. */
    private static List<String> keysRead(String cls, String src, Map<String, String> constants) {
        List<String> names = new ArrayList<String>();
        Matcher m = GETTER.matcher(src);
        while (m.find()) {
            if (!COMMON_NAMES.contains(m.group(2)) || CONFIGURATION.matcher(m.group(1)).find()) {
                addName(names, cls, m.group(2), m.group(3), constants);
            }
        }
        m = MATCHER_EXCLUDES.matcher(src);
        while (m.find()) {
            if (CONFIGURATION.matcher(m.group(1)).find()) {
                addName(names, cls, "matcher", m.group(3), constants);
            }
        }
        m = OWN_GETTER.matcher(src);
        while (m.find()) {
            addName(names, cls, m.group(1), m.group(2), constants);
        }
        List<String> prefixes = RELATIVE.get(cls);
        if (prefixes == null) {
            return names;
        }
        List<String> ret = new ArrayList<String>();
        for (String prefix : prefixes) {
            for (String name : names) {
                ret.add(prefix + name);
            }
        }
        return ret;
    }

    /** Adds the key that the argument of a getter stands for; a key built at run time is not known. */
    private static void addName(List<String> names, String cls, String getter, String argument,
                                Map<String, String> constants) {
        String key;
        if (argument.matches("\"[^\"]*\"")) {
            key = argument.substring(1, argument.length() - 1);
        } else {
            String name = argument.substring(argument.lastIndexOf('.') + 1);
            key = constants.get(cls + "." + name);
            if (key == null && name.matches("[A-Z_0-9]*[A-Z][A-Z_0-9]*")) {
                key = constants.get(name);
            }
        }
        if (key != null) {
            names.add("map".equals(getter) || "mapCfg".equals(getter) ? key + ".*" : key);
        }
    }

    private static String className(String path) {
        return path.substring(path.lastIndexOf('/') + 1).replace(".java", "");
    }

    private static String withoutComments(String src) {
        StringBuilder sb = new StringBuilder(src.length());
        Matcher m = TOKEN.matcher(src);
        int last = 0;
        while (m.find()) {
            if (m.group().charAt(0) == '/') {
                sb.append(src, last, m.start()).append(' ');
                last = m.end();
            }
        }
        return sb.append(src.substring(last)).toString();
    }

    /** The string literals of a source without comments. */
    private static List<String> literals(String code) {
        List<String> ret = new ArrayList<String>();
        Matcher m = TOKEN.matcher(code);
        while (m.find()) {
            if (m.group().charAt(0) == '"') {
                ret.add(m.group().substring(1, m.group().length() - 1));
            }
        }
        return ret;
    }

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    private static Map<String, String> src(String... pathAndSource) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < pathAndSource.length; i += 2) {
            m.put(pathAndSource[i], pathAndSource[i + 1]);
        }
        return m;
    }

    private static final Set<String> NONE = Collections.emptySet();

    /** {@link #violations} with no lists but those given; {@link #HTTP_MAP} is on the closed list. */
    private static List<String> madeUp(Map<String, String> sources, Set<String> closedList, Set<String> known) {
        return violations(sources, closedList, NONE, NONE, known);
    }

    @Test
    public void aNewLiteralWithThePrefixIsAViolation() {
        assertEquals(Collections.singletonList("A.java: literal zorka.new.thing is on no list"),
                madeUp(src("A.java", "class A { String s = \"zorka.new.thing\"; }"), NONE, NONE));
    }

    @Test
    public void anEntryThatNoSourceHasIsAViolation() {
        assertEquals(Collections.singletonList("closed list: no source has zorka.gone"),
                madeUp(src("A.java", "class A { }"), set("zorka.gone"), NONE));
        assertEquals(Collections.singletonList("list of no keys: no source has zorka.gone"),
                violations(src("A.java", "class A { }"), NONE, NONE, set("zorka.gone"), NONE));
    }

    @Test
    public void aKeyReadThatIsNotKnownIsAViolation() {
        String source = "class A {\n"
                + "  static final String PROP = \"a.constant\";\n"
                + "  void f(Config cfg, Map<String, String> conf) {\n"
                + "    cfg.intCfg(\"a.literal\", 1); boolCfg(PROP, true); config.mapCfg(\"a.map\"); map.get(\"other\");\n"
                + "  }\n"
                + "}";
        assertEquals(Arrays.asList(
                        "A.java: key a.literal is read and missing in known-keys.txt",
                        "A.java: key a.constant is read and missing in known-keys.txt"),
                madeUp(src("A.java", source), NONE, NONE));

        assertEquals(Collections.singletonList("x/HttpClient.java: key tracer.net.new is read and missing in "
                        + "known-keys.txt"),
                madeUp(src("x/HttpClient.java", "class HttpClient { String s = conf.get(\"new\"); }"), NONE, NONE));
    }

    @Test
    public void theSecondKeyOfAMatcherThatIsNotKnownIsAViolation() {
        String source = "class A {\n"
                + "  static final String EXCLUDES = \"b.exclude\";\n"
                + "  void f(ModuleConfig cfg) {\n"
                + "    cfg.matcher(\"a.include\", \"a.exclude\"); cfg.matcher(\"b.include\",\n"
                + "        EXCLUDES); pattern.matcher(\"c.text\", \"c.other\");\n"
                + "  }\n"
                + "}";
        assertEquals(Arrays.asList(
                        "A.java: key a.exclude is read and missing in known-keys.txt",
                        "A.java: key b.exclude is read and missing in known-keys.txt"),
                madeUp(src("A.java", source), NONE, set("a.include", "b.include")));
    }

    @Test
    public void listedLiteralsKnownKeysAndCommentsAreFine() {
        String source = "class A {\n"
                + "  // \"zorka.in.a.comment\" and cfg.get(\"commented\")\n"
                + "  /* \"zorka.in.a.block\" */\n"
                + "  char quote = '\"';\n"
                + "  String url = \"http://host\"; // \"zorka.at.the.end\"\n"
                + "  String s = cfg.stringCfg(\"zorka.listed\", null);\n"
                + "}";
        assertEquals(Collections.<String>emptyList(),
                madeUp(src("A.java", source), set("zorka.listed"), set("zorka.listed")));
        assertEquals("a literal after a string with two slashes is read", 1,
                madeUp(src("A.java", "class A { String[] s = {\"//\", \"zorka.x\"}; }"), NONE, NONE).size());
    }

    private static List<String> knownKeys() throws IOException {
        List<String> ret = new ArrayList<String>();
        try (InputStream is = KeyMapping.class.getResourceAsStream(KeyMapping.KNOWN_KEYS)) {
            assertNotNull(KeyMapping.KNOWN_KEYS, is);
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                ret.add(line);
            }
        }
        return ret;
    }

    /** The sources of the Agent; this module is left out, as the lists themselves would satisfy the checks. */
    private static Map<String, String> agentSources() throws Exception {
        File root = repoRoot();
        Map<String, String> sources = new TreeMap<String, String>();
        for (String top : new String[]{"agent", "shared"}) {
            File[] modules = new File(root, top).listFiles();
            assertNotNull(top, modules);
            for (File module : modules) {
                File main = new File(module, "src/main/java");
                if (main.isDirectory() && !"zorka-embedded".equals(module.getName())) {
                    collect(root.toPath(), main.toPath(), sources);
                }
            }
        }
        assertTrue("sources found: " + sources.size(), sources.size() > 100);
        return sources;
    }

    private static void collect(Path root, Path dir, Map<String, String> out) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) walk.filter(p -> p.toString().endsWith(".java"))::iterator) {
                out.put(root.relativize(f).toString().replace(File.separatorChar, '/'),
                        new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            }
        }
    }

    /** The root of the source tree: the nearest parent of this test's classes that has {@code agent/zorka-core}. */
    private static File repoRoot() throws Exception {
        File f = new File(KeySourcesUnitTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        while (f != null && !new File(f, "agent/zorka-core/src/main/java").isDirectory()) {
            f = f.getParentFile();
        }
        assertNotNull("source tree root not found above the test classes", f);
        return f;
    }

    @Test
    public void theListsMatchTheSources() throws Exception {
        Set<String> exceptions = new HashSet<String>(KeyMapping.REFUSED.keySet());
        exceptions.add("zorka.enabled");

        List<String> v = violations(agentSources(), KeyMapping.CLOSED_LIST, exceptions, NO_KEYS,
                new HashSet<String>(knownKeys()));

        assertEquals("", String.join("\n", v));
    }

    @Test
    public void everyKnownKeyHasItsOwnPropertyAndVariable() throws Exception {
        List<String> keys = knownKeys();
        assertEquals("a key twice", new HashSet<String>(keys).size(), keys.size());

        Map<String, String> variables = new HashMap<String, String>();
        for (String key : keys) {
            String property = KeyMapping.propertyName(key);
            assertEquals(property, key, KeyMapping.agentKey(property));
            // a level for the log keys, and no tracer type that is refused
            variables.put(KeyMapping.variableName(property), "DEBUG");
        }
        assertEquals("two keys with one variable name", keys.size(), variables.size());

        KeyMapping mapping = KeyMapping.of(Collections.<String, String>emptyMap(), variables, new Properties());

        assertEquals(new TreeSet<String>(keys), new TreeSet<String>(mapping.keys().keySet()));
        for (String name : KeyMapping.CLOSED_LIST) {
            assertTrue(name + " is not in known-keys.txt", keys.contains(name));
        }
    }

    @Test
    public void nothingUsesTheReservedPrefix() throws Exception {
        for (String key : knownKeys()) {
            assertFalse(key, key.startsWith("adapter.") || key.startsWith(EmbeddedAgent.ADAPTER_PREFIX));
        }
        for (ModuleCatalog.Entry entry : BuiltinModules.catalog().entries()) {
            assertNotEquals("adapter", entry.id());
        }
        for (Map.Entry<String, String> e : agentSources().entrySet()) {
            assertFalse(e.getKey(), literals(withoutComments(e.getValue())).contains("adapter"));
        }
    }
}
