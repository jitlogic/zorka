package com.jitlogic.zorka.ext.sample;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.ext.sample.it.ExitingProcessor;
import com.jitlogic.zorka.ext.testkit.ExtensionTestKit;
import com.jitlogic.zorka.ext.testkit.ExtensionTestKit.Stage;
import com.jitlogic.zorka.util.ExtCheckCommand;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.*;

/**
 * The packaged sample jar (system property {@code sample.jar}, built before failsafe runs) through the real loader
 * and the {@code ext-check} command.
 */
public class SampleExtensionIT {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static File sampleJar() {
        String path = System.getProperty("sample.jar");
        assertNotNull("system property sample.jar", path);
        File jar = new File(path);
        assertTrue(jar + " exists", jar.isFile());
        return jar;
    }

    /** Runs {@code ext-check <jar>}; returns the exit code, the output goes to {@code out}. */
    private static int extCheck(File jar, ByteArrayOutputStream out) throws IOException {
        PrintStream ps = new PrintStream(out, true, "UTF-8");
        return ExtCheckCommand.run(new String[]{"ext-check", jar.getPath()}, ps, ps);
    }

    /** The sample jar's entries plus a class that calls {@code System.exit}. */
    private File negativeJar() throws IOException {
        File jar = new File(tmp.newFolder(), "sample-exiting.jar");
        try (JarFile in = new JarFile(sampleJar());
             JarOutputStream out = new JarOutputStream(new FileOutputStream(jar), in.getManifest())) {
            Enumeration<JarEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.getName().equals("META-INF/MANIFEST.MF")) {
                    continue;
                }
                out.putNextEntry(new JarEntry(e.getName()));
                if (!e.isDirectory()) {
                    try (InputStream is = in.getInputStream(e)) {
                        copy(is, out);
                    }
                }
                out.closeEntry();
            }
            out.putNextEntry(new JarEntry("com/jitlogic/zorka/ext/sample/it/ExitingProcessor.class"));
            try (InputStream is = ExitingProcessor.class.getResourceAsStream("ExitingProcessor.class")) {
                copy(is, out);
            }
            out.closeEntry();
        }
        return jar;
    }

    private static void copy(InputStream in, java.io.OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
        }
    }

    @Test
    public void extCheckAcceptsTheSampleJar() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(out.toString("UTF-8"), 0, extCheck(sampleJar(), out));
    }

    @Test
    public void sampleJarLoadsThroughTheRealLoaderAndRecordsTheRequest() throws Exception {
        try (ExtensionTestKit kit = ExtensionTestKit.forJar(sampleJar()).start()) {
            assertEquals(kit.extension().reason(), ExtensionStatus.LOADED, kit.extension().status());
            assertEquals("sample", kit.extension().id());

            assertEquals(Collections.singletonList("sample/tomcat"),
                    kit.trigger("org.apache.catalina.core.StandardHostValve"));
            AgentModule module = kit.module("sample/tomcat");
            assertSame(kit.extension().classLoader(), module.getClass().getClassLoader());
            assertNotSame(TomcatSampleModule.class, module.getClass());

            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("REQ", new FakeRequest("GET", "/hello"));
            kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec);

            assertEquals("GET /hello", kit.traceAttrs().get("sample.request"));
            assertEquals("1", kit.zabbix("sample.requests[]"));
        }
    }

    @Test
    public void jarThatCallsSystemExitIsRefused() throws Exception {
        File jar = negativeJar();

        try (ExtensionTestKit kit = ExtensionTestKit.forJar(jar).start()) {
            assertEquals(ExtensionStatus.REFUSED, kit.extension().status());
            assertTrue(kit.trigger("org.apache.catalina.core.StandardHostValve").isEmpty());
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(1, extCheck(jar, out));
        assertTrue(out.toString("UTF-8"), out.toString("UTF-8").contains("forbidden java.lang.System.exit"));
    }
}
