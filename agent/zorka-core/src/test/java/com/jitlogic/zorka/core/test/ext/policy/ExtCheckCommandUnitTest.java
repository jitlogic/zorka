package com.jitlogic.zorka.core.test.ext.policy;

import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import com.jitlogic.zorka.util.ExtCheckCommand;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static com.jitlogic.zorka.core.test.ext.policy.PolicyCheckUnitTest.FIXTURES;
import static com.jitlogic.zorka.core.test.ext.policy.PolicyCheckUnitTest.fixture;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExtCheckCommandUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private File jar(String name, String... fixtures) throws IOException {
        File f = tmp.newFile(name);
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(f))) {
            for (String fx : fixtures) {
                jos.putNextEntry(new JarEntry((FIXTURES + fx).replace('.', '/') + ".class"));
                jos.write(fixture(fx));
                jos.closeEntry();
            }
        }
        return f;
    }

    private File jarWithClassPath(String name, String classPath, String... fixtures) throws IOException {
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        mf.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        File f = tmp.newFile(name);
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(f), mf)) {
            for (String fx : fixtures) {
                jos.putNextEntry(new JarEntry((FIXTURES + fx).replace('.', '/') + ".class"));
                jos.write(fixture(fx));
                jos.closeEntry();
            }
        }
        return f;
    }

    private int run(String... args) {
        return ExtCheckCommand.run(args, new PrintStream(out), new PrintStream(err));
    }

    private static String nl(String... lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append(System.lineSeparator());
        }
        return sb.toString();
    }

    @Test
    public void testCleanJarPasses() throws IOException {
        File jar = jar("ok.jar", "ApiOnly");
        assertEquals(0, run("ext-check", jar.getPath()));
        assertEquals(nl("ext-check: " + jar.getPath() + ": OK"), out.toString());
        assertEquals("", err.toString());
    }

    @Test
    public void testViolationsAreListed() throws IOException {
        File jar = jar("bad.jar", "ExitUse", "CoreUse");
        assertEquals(1, run("ext-check", jar.getPath()));
        String[] lines = out.toString().split(System.lineSeparator());
        assertEquals(3, lines.length);
        assertEquals(FIXTURES + "CoreUse method run()Ljava/lang/Object;", lines[0].substring(0, lines[0].indexOf(" line")));
        assertEquals(true, lines[0].endsWith(": not allowed com.jitlogic.zorka.core.UtilLib"));
        assertEquals(true, lines[1].startsWith(FIXTURES + "ExitUse method run()V line "));
        assertEquals(true, lines[1].endsWith(": forbidden java.lang.System.exit"));
        assertEquals("ext-check: " + jar.getPath() + ": 2 violation(s)", lines[2]);
        assertEquals("", err.toString());
    }

    @Test
    public void testClassPathIsAViolation() throws IOException {
        File jar = jarWithClassPath("cp.jar", "lib/bad.jar", "ApiOnly");
        assertEquals(1, run("ext-check", jar.getPath()));
        assertEquals(nl("unsupported Class-Path 'lib/bad.jar'", "ext-check: " + jar.getPath() + ": 1 violation(s)"),
                out.toString());
        assertEquals("", err.toString());
    }

    @Test
    public void testJarIndexIsAViolation() throws IOException {
        File jar = TestExtJar.addEntry(jar("idx.jar", "ApiOnly"), "META-INF/INDEX.LIST", "x".getBytes());
        assertEquals(1, run("ext-check", jar.getPath()));
        assertEquals(nl("unsupported META-INF/INDEX.LIST", "ext-check: " + jar.getPath() + ": 1 violation(s)"),
                out.toString());
    }

    @Test
    public void testLinkProblemComesBeforeClassViolations() throws IOException {
        File jar = jarWithClassPath("both.jar", "lib/bad.jar", "ExitUse");
        assertEquals(1, run("ext-check", jar.getPath()));
        String[] lines = out.toString().split(System.lineSeparator());
        assertEquals(3, lines.length);
        assertEquals("unsupported Class-Path 'lib/bad.jar'", lines[0]);
        assertTrue(lines[1], lines[1].startsWith(FIXTURES + "ExitUse method run()V"));
        assertEquals("ext-check: " + jar.getPath() + ": 2 violation(s)", lines[2]);
    }

    @Test
    public void testUsageErrors() throws IOException {
        assertEquals(2, run("ext-check"));
        assertEquals(2, run("ext-check", "a.jar", "b.jar"));
        assertEquals(2, run("ext-check", new File(tmp.getRoot(), "missing.jar").getPath()));
        assertEquals("", out.toString());
        assertEquals(true, err.toString().contains("ext-check"));
    }

    @Test
    public void testMissingJarSaysNoSuchFile() {
        String path = new File(tmp.getRoot(), "missing.jar").getPath();
        assertEquals(2, run("ext-check", path));
        assertEquals("", out.toString());
        assertEquals(nl("ext-check: " + path + ": no such file"), err.toString());
    }

    @Test
    public void testNonZipFileGivesReason() throws IOException {
        File f = tmp.newFile("notazip.jar");
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write("not a zip".getBytes());
        }
        assertEquals(2, run("ext-check", f.getPath()));
        assertEquals("", out.toString());
        String msg = err.toString();
        assertTrue(msg, msg.startsWith("ext-check: " + f.getPath() + ": java.util.zip.ZipException"));
    }

    @Test
    public void testTamperedSignedJarIsCheckedNotRejected() throws IOException {
        File jar = PolicyCheckUnitTest.tamperedSignedJar(tmp.newFolder("signed"), "ExitUse", "ApiOnly");
        assertEquals(err.toString(), 0, run("ext-check", jar.getPath()));
        assertEquals(nl("ext-check: " + jar.getPath() + ": OK"), out.toString());
    }
}
