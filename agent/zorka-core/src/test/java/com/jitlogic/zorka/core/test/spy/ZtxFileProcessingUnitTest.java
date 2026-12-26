package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.util.ZorkaUtilMain;
import com.jitlogic.zorka.util.ztx.ZtxProcReader;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import com.jitlogic.zorka.core.spy.tuner.AbstractZtxReader;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.util.*;

import static org.junit.Assert.*;

public class ZtxFileProcessingUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private List<String> lst = new ArrayList<String>();
    private File tmpDir;
    private File ztxLog;
    private SymbolRegistry registry = new SymbolRegistry();

    @Before
    public void setUp() throws Exception {
        tmpDir = tmp.getRoot();
        ztxLog = new File(tmpDir, "_log.ztx");

    }



    @Test
    public void addCreatesMissingLogDirectory() throws Exception {
        File ztxDir = new File(tmpDir, "tuner");
        File log = new File(ztxDir, "_log.ztx");
        assertFalse(ztxDir.exists());

        ZtxMatcherSet zms = new ZtxMatcherSet(ztxDir, log, registry, true, true);
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertTrue("Log directory should be created", ztxDir.isDirectory());
        assertEquals(Collections.singletonList("test.myapp|SomeClass1|someMethod|()V"), readLines(log));
    }

    @Test
    public void addCreatesNestedMissingLogDirectory() throws Exception {
        File log = new File(tmpDir, "a/b/_log.ztx");

        ZtxMatcherSet zms = new ZtxMatcherSet(new File(tmpDir, "tuner"), log, registry, true, true);
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertEquals(Collections.singletonList("test.myapp|SomeClass1|someMethod|()V"), readLines(log));
    }

    @Test
    public void classesOutsideThePatternsAreNotRegistered() {
        ZtxMatcherSet zms = new ZtxMatcherSet(new File(tmpDir, "tuner"), ztxLog, registry, true, false);

        assertFalse(zms.classMatch("java.lang.Runtime"));
        assertFalse("a symbol was registered", registry.hasSymbol(1));

        assertTrue(zms.classMatch("test.myapp.SomeClass1"));
    }

    /** Thousands of excluded methods are never recorded, so their names need no place in the symbol registry. */
    @Test
    public void excludedMethodsAreNotRegistered() {
        ZtxMatcherSet zms = new ZtxMatcherSet(new File("src/test/resources/tuner"), ztxLog, registry, true, true);

        assertTrue(zms.classMatch("test.myapp.SomeClass"));
        assertFalse(zms.methodMatch("test.myapp.SomeClass", null, null, null, 1, "myMethod", "()V", null));
        assertTrue(zms.methodMatch("test.myapp.SomeClass", null, null, null, 1, "tracedMethod", "()V", null));

        assertFalse("a method was registered", registry.hasMethod(1));
        assertFalse("a symbol was registered", registry.hasSymbol(1));
    }

    @Test
    public void exclusionIsFoundByMethodId() {
        ZtxMatcherSet zms = new ZtxMatcherSet(new File(tmpDir, "tuner"), ztxLog, registry, true, false);
        int mid = registry.methodId("test.myapp.SomeClass1", "someMethod", "()V");
        int other = registry.methodId("test.myapp.SomeClass1", "otherMethod", "()V");

        assertFalse(zms.isExcluded(mid));
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertTrue(zms.isExcluded(mid));
        assertFalse(zms.isExcluded(other));
        assertFalse("unknown id", zms.isExcluded(1000));
        assertTrue(zms.classMatch("test.myapp.SomeClass1"));

        zms.clear();
        assertFalse(zms.isExcluded(mid));
    }

    /**
     * A carrier thread runs endBlocking (JDK 25) while its virtual thread is not yet unmounted: tracer code that waits
     * there for a lock which that virtual thread is next to get never ends.
     */
    @Test
    public void carrierThreadCodeOfTheJdkIsNotTraced() {
        ZtxMatcherSet zms = new ZtxMatcherSet(new File(tmpDir, "tuner"), ztxLog, registry, true, true);

        assertFalse(zms.classMatch("jdk.internal.misc.CarrierThread"));
    }

    private static List<String> readLines(File f) throws Exception {
        return java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    public void ztxFileReadUnitTest() throws Exception {
        final List<String[]> rslt = new ArrayList<String[]>();
        AbstractZtxReader er = new AbstractZtxReader() {
            @Override
            public void add(String p, String c, String m, String s) {
                rslt.add(new String[]{p, c, m, s});
            }
        };
        er.read(this.getClass().getResourceAsStream("/tuner/test.ztx"));
        assertEquals(6, rslt.size());
    }

    @Test
    public void ztxMatcherSetInitUnitTest() throws Exception {
        ZtxMatcherSet zms = new ZtxMatcherSet(
                new File("src/test/resources/tuner"),
                ztxLog, registry, true, true);

        Map<String,String> pkgs = CoreTestUtil.getField(zms, "ztxs");
        assertTrue(pkgs.size() > 2);
        assertTrue(pkgs.containsKey("test"));
    }

    @Test
    public void ztxMatcherSetLoadUnitTest() throws Exception {
        ZtxMatcherSet zms = new ZtxMatcherSet(
                new File("src/test/resources/tuner"),
                ztxLog, registry, true, true);

        // classMatch goes first: it loads the .ztx file of the package
        assertTrue("Class with an excluded method is not traced", zms.classMatch("test.myapp.SomeClass"));
        assertFalse("Excluded method is traced",
                zms.methodMatch("test.myapp.SomeClass", null, null, null, 1, "myMethod", "()V", null));
        assertTrue("Other method of the same class is not traced",
                zms.methodMatch("test.myapp.SomeClass", null, null, null, 1, "tracedMethod", "()V", null));
        assertTrue("Class without entries is not traced", zms.classMatch("test.myapp.SomeClass1"));
    }

    @Test
    public void ztxTunerFileOverridesEmbeddedFileOfSameName() throws Exception {
        File tuner = new File(tmpDir, "tuner");
        assertTrue(tuner.mkdirs());
        File override = new File(tuner, "org.springframework.ztx");
        write(override, "org.springframework.ztxprobe|Excluded|run|()V\n");
        write(new File(tuner, "_local.ztx"), "com.example.ztxlocal|Local|run|()V\n");

        ZtxMatcherSet zms = new ZtxMatcherSet(tuner, ztxLog, registry, true, true);

        Map<String,String> ztxs = CoreTestUtil.getField(zms, "ztxs");
        assertEquals("file:" + override.getPath(), ztxs.get("org.springframework"));
        assertTrue("prefix present only in pkgs.lst stays embedded",
                ztxs.get("org.hibernate").startsWith("classpath:/com/jitlogic/zorka/ztx/"));

        assertFalse("_*.ztx file is loaded at construction",
                zms.methodMatch("com.example.ztxlocal.Local", null, null, null, 1, "run", "()V", null));

        assertTrue(zms.classMatch("org.springframework.ztxprobe.Excluded"));
        assertFalse("tuner file was not loaded",
                zms.methodMatch("org.springframework.ztxprobe.Excluded", null, null, null, 1, "run", "()V", null));
        assertTrue("embedded file was not loaded",
                zms.methodMatch("org.springframework.aop.TrueClassFilter", null, null, null, 1,
                        "matches", "(Ljava/lang/Class;)Z", null));
    }

    private static void write(File f, String content) throws Exception {
        java.io.FileOutputStream os = new java.io.FileOutputStream(f);
        try {
            os.write(content.getBytes("UTF-8"));
        } finally {
            os.close();
        }
    }

    @Test
    public void ztxMatcherSetAddDefUnitTest() {
        ZtxMatcherSet zms = new ZtxMatcherSet(
                new File("src/test/resources/tuner"),
                ztxLog, registry, true, true);
        assertTrue(zms.methodMatch("test.myapp.SomeClass1", null, null, null, 1, "someMethod", "()V", null));
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");
        assertFalse(zms.methodMatch("test.myapp.SomeClass1", null, null, null, 1, "someMethod", "()V", null));
        assertTrue(zms.methodMatch("test.myapp.SomeClass1", null, null, null, 1, "otherMethod", "()V", null));
        assertTrue(ztxLog.length() > 0);
    }

    @Test
    public void initialExclusionsCoverJdkProxiesAndGeneratedAccessors() {
        ZtxMatcherSet zms = new ZtxMatcherSet(new File(tmpDir, "tuner"), ztxLog, registry, true, true);

        String[] excluded = {
                "jdk.proxy2.$Proxy17",
                "com.sun.proxy.$Proxy5",
                "com.example.$Proxy3",
                "$Proxy1",
                "jdk.internal.reflect.GeneratedMethodAccessor5",
                "jdk.internal.reflect.GeneratedConstructorAccessor7",
                "jdk.internal.reflect.GeneratedSerializationConstructorAccessor2",
                "sun.reflect.GeneratedMethodAccessor5",
                "java.util.HashMap"
        };
        for (String cn : excluded) {
            assertFalse("Excluded class is traced: " + cn,
                    zms.methodMatch(cn, null, null, null, 1, "invoke", "(Ljava/lang/Object;)V", null));
        }

        assertTrue("Application class with Proxy in its name is excluded",
                zms.methodMatch("com.example.ProxyFactory", null, null, null, 1, "invoke", "(Ljava/lang/Object;)V", null));
        assertTrue("Application class is excluded",
                zms.methodMatch("com.example.Service", null, null, null, 1, "invoke", "(Ljava/lang/Object;)V", null));
    }

    /** Numbered class names change from run to run: they belong in the default masks, never in an embedded .ztx. */
    private static final String NUMBERED_PROXY_OR_ACCESSOR = "\\$Proxy\\d+|Generated\\w*Accessor\\d*";

    @Test
    public void embeddedZtxFilesHaveNoNumberedProxyOrAccessorEntries() throws Exception {
        InputStream lst = getClass().getResourceAsStream("/com/jitlogic/zorka/ztx/pkgs.lst");
        assertNotNull("Embedded pkgs.lst not found", lst);
        Map<String,String> pkgs;
        try {
            pkgs = ZtxMatcherSet.readPkgsList(new InputStreamReader(lst, "UTF-8"));
        } finally {
            lst.close();
        }
        assertFalse("Embedded pkgs.lst names no files", pkgs.isEmpty());

        final List<String> numbered = new ArrayList<String>();
        final int[] entries = {0};
        for (String path : pkgs.values()) {
            final String res = path.substring("classpath:".length());
            InputStream is = getClass().getResourceAsStream(res);
            assertNotNull("Embedded file not found: " + res, is);
            AbstractZtxReader er = new AbstractZtxReader() {
                @Override
                public void add(String p, String c, String m, String s) {
                    entries[0]++;
                    if (c.matches(NUMBERED_PROXY_OR_ACCESSOR)) {
                        numbered.add(res + ": " + p + "." + c + "." + m);
                    }
                }
            };
            try {
                er.read(is);
            } finally {
                is.close();
            }
        }

        assertTrue("No entries read from the embedded files", entries[0] > 0);
        assertTrue("Numbered proxy or accessor entries (exclude them by mask in ZtxMatcherSet instead): " + numbered,
                numbered.isEmpty());
    }

    @Test
    public void pkgsListLineWithSurroundingWhitespaceYieldsTrimmedKey() throws Exception {
        Map<String,String> pkgs = ZtxMatcherSet.readPkgsList(
                new StringReader("org.foo.ztx  \n\t org.bar.ztx\n   \nplain.ztx\n"));

        assertEquals(new HashSet<String>(Arrays.asList("org.foo", "org.bar", "plain")), pkgs.keySet());
        assertEquals("classpath:/com/jitlogic/zorka/ztx/org.foo.ztx", pkgs.get("org.foo"));
        assertEquals("classpath:/com/jitlogic/zorka/ztx/org.bar.ztx", pkgs.get("org.bar"));
        assertEquals("classpath:/com/jitlogic/zorka/ztx/plain.ztx", pkgs.get("plain"));
    }

    private void check(NavigableMap<String,NavigableMap<String,NavigableMap<String,NavigableSet<String>>>> data,
            String pkg, String cls, String met, String sig) {
        assertNotNull("Package not found: " + pkg, data.get(pkg));
        assertNotNull("Class not found: " + cls, data.get(pkg).get(cls));
        assertNotNull("Method not found: " + met, data.get(pkg).get(cls).get(met));
        assertTrue("Signature not found: " + sig, data.get(pkg).get(cls).get(met).contains(sig));
    }

    @Test
    public void ztxProcReaderTest() throws Exception {
        NavigableMap<String,NavigableMap<String,NavigableMap<String,NavigableSet<String>>>> idata
                = new TreeMap<String, NavigableMap<String, NavigableMap<String, NavigableSet<String>>>>();

        new ZtxProcReader(idata).read("src/test/resources/tuner/test2.ztx");

        check(idata,"test.myapp", "SomeClass", "otherMethod", "()V");
    }

    @Test
    public void ztxToolMergeTwoFilesNoFiltering() throws Exception {
        File outf = new File(tmpDir, "out.ztx");
        String[] args = {
                "ztx", "-o", outf.getPath(),
                "-f", "src/test/resources/tuner/test.ztx",
                "-f", "src/test/resources/tuner/test2.ztx"
        };
        ZorkaUtilMain.main(args);

        assertTrue(outf.isFile());
        assertTrue(outf.length() > 0);

        NavigableMap<String,NavigableMap<String,NavigableMap<String,NavigableSet<String>>>> idata
                = new TreeMap<String, NavigableMap<String, NavigableMap<String, NavigableSet<String>>>>();

        new ZtxProcReader(idata).read(outf);

        check(idata, "test.myapp", "SomeClass", "myMethod", "()V");
        check(idata, "test.myapp", "SomeClass", "otherMethod", "()V");

        assertNotNull(idata.get("test.otherapp"));
    }

    @Test
    public void ztxToolMergeWithFilterIncl() throws Exception {
        File outf = new File(tmpDir, "out.ztx");
        String[] args = {
                "ztx", "-o", outf.getPath(),
                "-f", "src/test/resources/tuner/test.ztx",
                "-f", "src/test/resources/tuner/test2.ztx",
                "-i", "test.myapp"
        };
        ZorkaUtilMain.main(args);

        assertTrue(outf.isFile());

        NavigableMap<String,NavigableMap<String,NavigableMap<String,NavigableSet<String>>>> idata
                = new TreeMap<String, NavigableMap<String, NavigableMap<String, NavigableSet<String>>>>();

        new ZtxProcReader(idata).read(outf);

        assertNotNull(idata.get("test.myapp"));
        assertEquals(1, idata.size());
    }

    @Test
    public void ztxToolMergeWithFilterExcl() throws Exception {
        File outf = new File(tmpDir, "out.ztx");
        String[] args = {
                "ztx", "-o", outf.getPath(),
                "-f", "src/test/resources/tuner/test.ztx",
                "-f", "src/test/resources/tuner/test2.ztx",
                "-x", "test.myapp"
        };
        ZorkaUtilMain.main(args);

        assertTrue(outf.isFile());

        NavigableMap<String,NavigableMap<String,NavigableMap<String,NavigableSet<String>>>> idata
                = new TreeMap<String, NavigableMap<String, NavigableMap<String, NavigableSet<String>>>>();

        new ZtxProcReader(idata).read(outf);

        assertNull(idata.get("test.myapp"));
        assertNotNull(idata.get("test.otherapp"));
        assertEquals(2, idata.size());

    }

    @Test
    public void withoutDirectoriesExclusionsStayInMemoryAndEmbeddedFilesAreRead() {
        ZtxMatcherSet zms = new ZtxMatcherSet(null, null, registry, true, true);

        assertTrue(zms.classMatch("org.springframework.aop.TrueClassFilter"));
        assertFalse("embedded file was not read", zms.methodMatch("org.springframework.aop.TrueClassFilter", null,
                null, null, 1, "matches", "(Ljava/lang/Class;)Z", null));

        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertFalse(zms.methodMatch("test.myapp.SomeClass1", null, null, null, 1, "someMethod", "()V", null));
    }

    private static AgentInstance homelessAgent(String... kv) {
        Properties props = new Properties();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        return new AgentInstance(new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> key),
                new TestSpyRetransformer());
    }

    @Test
    public void agentWithoutHomeDirectoryGivesTheTunerNoFiles() throws Exception {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        ZtxMatcherSet zms = homelessAgent().getTracerMatcherSet();

        assertNull(CoreTestUtil.<File>getField(zms, "ztxDir"));
        assertNull(CoreTestUtil.<File>getField(zms, "ztxLog"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void tunerLogWithoutTunerDirectoryHasNoEffect() throws Exception {
        File log = new File(tmpDir, "xlog.ztx");
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        ZtxMatcherSet zms = homelessAgent("tracer.tuner.xlog", log.getPath()).getTracerMatcherSet();
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertNull(CoreTestUtil.<File>getField(zms, "ztxLog"));
        assertFalse(log.exists());
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void tunerDirectoryOfAnAgentWithoutHomeDirectoryIsUsed() throws Exception {
        File dir = new File(tmpDir, "tuned");

        ZtxMatcherSet zms = homelessAgent("tracer.tuner.dir", dir.getPath()).getTracerMatcherSet();
        zms.add("test.myapp.SomeClass1", "someMethod", "()V");

        assertEquals(Collections.singletonList("test.myapp|SomeClass1|someMethod|()V"),
                readLines(new File(dir, "_log.ztx")));
    }
}
