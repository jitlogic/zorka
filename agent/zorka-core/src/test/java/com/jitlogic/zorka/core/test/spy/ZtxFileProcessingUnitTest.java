package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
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

        assertFalse("Class is present in exclusions", zms.classMatch("test.myapp.SomeClass"));
        assertTrue("Class is absent in exclusions", zms.classMatch("test.myapp.SomeClass1"));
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

        assertFalse("tuner file was loaded", zms.classMatch("org.springframework.ztxprobe.Excluded"));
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
        assertTrue(ztxLog.length() > 0);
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
}
