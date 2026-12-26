package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.core.util.DaemonThreadFactory;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.*;

/**
 * Every thread of the agent is an {@code AgentThread} from {@code AgentThreadFactory}: the sources of
 * {@code agent/ * /src/main/java} and {@code shared/ * /src/main/java} hold no {@code new Thread(}, no
 * {@code new AgentThread(} outside the factory and no {@code Executors.new...} without a {@link DaemonThreadFactory}.
 */
public class AgentThreadSourcesUnitTest {

    private static final Pattern NEW_THREAD = Pattern.compile("\\bnew\\s+Thread\\s*\\(");
    private static final Pattern NEW_AGENT_THREAD = Pattern.compile("\\bnew\\s+AgentThread\\s*\\(");
    /** The one file that constructs an {@code AgentThread}. */
    private static final String FACTORY =
        "shared/zorka-common/src/main/java/com/jitlogic/zorka/common/util/AgentThreadFactory.java";
    private static final Pattern EXECUTORS_NEW = Pattern.compile("\\bExecutors\\s*\\.\\s*new\\w+\\s*\\(");

    /** Violations of the rule in the given sources (path to source text), as {@code path:line: text}. */
    static List<String> violations(Map<String, String> sources) {
        List<String> ret = new ArrayList<String>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            String src = withoutComments(e.getValue());
            Matcher m = NEW_THREAD.matcher(src);
            while (m.find()) {
                ret.add(e.getKey() + ":" + lineOf(src, m.start()) + ": new Thread( - use AgentThreadFactory");
            }
            m = NEW_AGENT_THREAD.matcher(src);
            while (!FACTORY.equals(e.getKey()) && m.find()) {
                ret.add(e.getKey() + ":" + lineOf(src, m.start()) + ": new AgentThread( - use AgentThreadFactory");
            }
            m = EXECUTORS_NEW.matcher(src);
            while (m.find()) {
                int end = src.indexOf(';', m.start());
                String statement = src.substring(m.start(), end < 0 ? src.length() : end);
                if (!statement.contains("DaemonThreadFactory")) {
                    ret.add(e.getKey() + ":" + lineOf(src, m.start()) + ": Executors.new... without DaemonThreadFactory");
                }
            }
        }
        return ret;
    }

    /** Blanks comments (keeping line numbers). */
    private static String withoutComments(String src) {
        StringBuilder sb = new StringBuilder(src.length());
        Matcher m = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL).matcher(src);
        int last = 0;
        while (m.find()) {
            sb.append(src, last, m.start());
            for (char c : m.group().toCharArray()) sb.append(c == '\n' ? '\n' : ' ');
            last = m.end();
        }
        sb.append(src.substring(last));
        return sb.toString().replaceAll("(?m)^\\s*//.*$", "");
    }

    private static int lineOf(String src, int pos) {
        int line = 1;
        for (int i = 0; i < pos; i++) if (src.charAt(i) == '\n') line++;
        return line;
    }

    private static Map<String, String> src(String... pathAndSource) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < pathAndSource.length; i += 2) m.put(pathAndSource[i], pathAndSource[i + 1]);
        return m;
    }

    @Test
    public void plainThreadsAreViolations() {
        assertEquals(1, violations(src("A.java", "class A { void f(Runnable r) { new Thread(r).start(); } }")).size());
        assertEquals(1, violations(src("A.java", "class A { void f(Runnable r) { new Thread (r); } }")).size());
        assertEquals(1, violations(src("A.java", "class A { Thread t = new Thread() { public void run() {} }; }")).size());
        assertEquals(1, violations(src("A.java", "class A { Thread t = new Thread(\n r, \"n\"); }")).size());
    }

    @Test
    public void executorsWithoutAgentFactoryAreViolations() {
        assertEquals(1, violations(src("A.java", "class A { Object e = Executors.newFixedThreadPool(4); }")).size());
        assertEquals(1, violations(src("A.java", "class A { Object e = Executors.newSingleThreadExecutor(r -> AgentThreadFactory.newThread(r)); }")).size());
    }

    @Test
    public void agentThreadsConstructedOutsideTheFactoryAreViolations() {
        assertEquals(1, violations(src("A.java", "class A { Thread t = new AgentThread(r); }")).size());
        assertEquals(1, violations(src("A.java", "class A { Thread t = new AgentThread (\n r, \"n\"); }")).size());
        assertEquals(1, violations(src("x/AgentThreadFactory.java", "class A { Thread t = new AgentThread(r); }")).size());
        assertTrue(violations(src(FACTORY, "class AgentThreadFactory { Thread t = new AgentThread(r); }")).isEmpty());
    }

    @Test
    public void agentThreadsAndAgentFactoriesAndCommentsAreFine() {
        assertTrue(violations(src("A.java", "class A { Thread t = AgentThreadFactory.newThread(r); }")).isEmpty());
        assertTrue(violations(src("A.java", "class A { Object e = Executors.newFixedThreadPool(4,\n new DaemonThreadFactory(\"x\")); }")).isEmpty());
        assertTrue(violations(src("A.java", "class A {\n // new Thread(r)\n /* Executors.newCachedThreadPool() */\n /**\n * a plain new Thread(r) is a bug\n */\n}")).isEmpty());
    }

    @Test
    public void violationNamesPathAndLine() {
        List<String> v = violations(src("x/B.java", "class B {\n\n void f() { new Thread(r); }\n}"));
        assertEquals(Collections.singletonList("x/B.java:3: new Thread( - use AgentThreadFactory"), v);
    }

    @Test
    public void noThreadOfTheAgentIsCreatedOutsideAgentThread() throws Exception {
        File root = repoRoot();
        Map<String, String> sources = new TreeMap<String, String>();
        for (String top : new String[]{"agent", "shared"}) {
            File[] modules = new File(root, top).listFiles();
            assertNotNull(top, modules);
            for (File module : modules) {
                File main = new File(module, "src/main/java");
                if (main.isDirectory()) {
                    collect(root.toPath(), main.toPath(), sources);
                }
            }
        }
        assertTrue("sources found: " + sources.size(), sources.size() > 100);
        assertTrue(sources.containsKey("agent/zorka-core/src/main/java/com/jitlogic/zorka/core/util/DaemonThreadFactory.java"));
        assertTrue(sources.containsKey(FACTORY));

        List<String> v = violations(sources);

        assertTrue("Threads must come from AgentThreadFactory (and Executors need a DaemonThreadFactory):\n"
                + String.join("\n", v),
            v.isEmpty());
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
        File f = new File(AgentThreadSourcesUnitTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        while (f != null && !new File(f, "agent/zorka-core/src/main/java").isDirectory()) {
            f = f.getParentFile();
        }
        assertNotNull("source tree root not found above the test classes", f);
        return f;
    }
}
