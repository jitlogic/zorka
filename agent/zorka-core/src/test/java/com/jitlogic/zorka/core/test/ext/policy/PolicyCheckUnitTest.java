package com.jitlogic.zorka.core.test.ext.policy;

import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation.Kind;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.Assume;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PolicyCheckUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final String FIXTURES = "com.jitlogic.zorka.core.test.ext.policy.fixtures.";

    /** Reads the class file of a fixture without loading the class. */
    static byte[] fixture(String simpleName) {
        String path = "/" + FIXTURES.replace('.', '/') + simpleName + ".class";
        try (InputStream is = PolicyCheckUnitTest.class.getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalStateException("No fixture class file: " + path);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static File jdkTool(String name) {
        File bin = new File(System.getProperty("java.home"), "bin");
        File f = new File(bin, name);
        return f.isFile() ? f : new File(bin, name + ".exe");
    }

    private static void exec(File dir, String... cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true).start();
        byte[] output = readAll(p.getInputStream());
        try {
            int rc = p.waitFor();
            if (rc != 0) {
                throw new IOException(Arrays.toString(cmd) + " -> " + rc + ": " + new String(output));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /**
     * Writes a jar with the class file of {@code signedFixture}, signs it with {@code jarsigner}, then replaces that
     * entry with the bytes of {@code replacementFixture}, so the entry's digest no longer matches the signature.
     * The test is skipped when the JDK has no {@code keytool}/{@code jarsigner}.
     */
    static File tamperedSignedJar(File dir, String signedFixture, String replacementFixture) throws IOException {
        File keytool = jdkTool("keytool");
        File jarsigner = jdkTool("jarsigner");
        Assume.assumeTrue(keytool.isFile() && jarsigner.isFile());
        String entry = (FIXTURES + signedFixture).replace('.', '/') + ".class";
        File signed = new File(dir, "signed.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(signed))) {
            jos.putNextEntry(new JarEntry(entry));
            jos.write(fixture(signedFixture));
            jos.closeEntry();
        }
        exec(dir, keytool.getPath(), "-genkeypair", "-keystore", "ks.p12", "-storetype", "PKCS12",
            "-storepass", "changeit", "-keypass", "changeit", "-alias", "k", "-keyalg", "EC",
            "-dname", "CN=test", "-validity", "2");
        exec(dir, jarsigner.getPath(), "-keystore", "ks.p12", "-storetype", "PKCS12", "-storepass", "changeit",
            signed.getPath(), "k");
        File tampered = new File(dir, "tampered.jar");
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(signed));
             ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tampered))) {
            for (ZipEntry e = zis.getNextEntry(); e != null; e = zis.getNextEntry()) {
                byte[] b = readAll(zis);
                zos.putNextEntry(new ZipEntry(e.getName()));
                zos.write(entry.equals(e.getName()) ? fixture(replacementFixture) : b);
                zos.closeEntry();
            }
        }
        return tampered;
    }

    static List<PolicyViolation> check(String... fixtures) {
        List<byte[]> classes = new ArrayList<byte[]>();
        for (String f : fixtures) {
            classes.add(fixture(f));
        }
        return PolicyCheck.extensionPolicy().checkClasses(classes);
    }

    private void assertForbidden(String fixture, String location, String target, String... extraFixtures) {
        List<String> all = new ArrayList<String>();
        all.add(fixture);
        all.addAll(Arrays.asList(extraFixtures));
        List<PolicyViolation> vs = check(all.toArray(new String[0]));
        assertEquals(fixture + ": " + vs, 1, vs.size());
        PolicyViolation v = vs.get(0);
        assertEquals(Kind.FORBIDDEN, v.kind());
        assertEquals(FIXTURES + fixture, v.className());
        assertEquals(location, v.location());
        assertEquals(target, v.target());
        if (location.startsWith("field ")) {
            assertEquals(-1, v.line());
        } else {
            assertTrue(fixture + " line " + v.line(), v.line() > 0);
        }
    }

    @Test
    public void testApiOnlyClassPasses() {
        assertEquals(0, check("ApiOnly").size());
    }

    @Test
    public void testClassForName() {
        assertForbidden("ForNameCall", "method load(Ljava/lang/String;)Ljava/lang/Class;", "java.lang.Class.forName");
    }

    @Test
    public void testClassForNameMethodReference() {
        assertForbidden("ForNameRef", "method loader()L" + (FIXTURES + "Loader").replace('.', '/') + ";",
            "java.lang.Class.forName", "Loader");
    }

    @Test
    public void testClassLoaderSubclass() {
        assertForbidden("LoaderSub", "method <init>()V", "java.lang.ClassLoader.<init>");
    }

    @Test
    public void testSetContextClassLoader() {
        assertForbidden("SetContextLoader", "method run()V", "java.lang.Thread.setContextClassLoader");
    }

    @Test
    public void testThreadSubclass() {
        assertForbidden("ThreadSub", "method <init>()V", "java.lang.Thread.<init>");
    }

    @Test
    public void testThreadStart() {
        assertForbidden("ThreadStart", "method run(Ljava/lang/Thread;)V", "java.lang.Thread.start");
    }

    @Test
    public void testExecutors() {
        assertForbidden("ExecutorsUse", "method run()Ljava/lang/Object;", "java.util.concurrent.Executors.newFixedThreadPool");
    }

    @Test
    public void testTimer() {
        assertForbidden("TimerUse", "method run()Ljava/lang/Object;", "java.util.Timer.<init>");
    }

    @Test
    public void testSystemExit() {
        assertForbidden("ExitUse", "method run()V", "java.lang.System.exit");
    }

    @Test
    public void testRuntimeHalt() {
        assertForbidden("RuntimeHalt", "method run()V", "java.lang.Runtime.halt");
    }

    @Test
    public void testRuntimeExec() {
        assertForbidden("RuntimeExec", "method run()Ljava/lang/Object;", "java.lang.Runtime.exec");
    }

    @Test
    public void testRuntimeAddShutdownHook() {
        assertForbidden("RuntimeHook", "method run(Ljava/lang/Thread;)V", "java.lang.Runtime.addShutdownHook");
    }

    @Test
    public void testUnsafe() {
        assertForbidden("UnsafeField", "field unsafe", "sun.misc.Unsafe");
    }

    @Test
    public void testInstrumentation() {
        assertForbidden("InstrumentField", "field inst", "java.lang.instrument.Instrumentation");
    }

    @Test
    public void testSetAccessible() {
        assertForbidden("SetAccessibleUse", "method run(Ljava/lang/reflect/Field;)V", "java.lang.reflect.Field.setAccessible");
    }

    // ---- allowlist, own classes, UNREADABLE, ordering -------------------------------------------------------

    /** Class with one static method per entry; each reference is a checkcast at the given line. */
    private static final class Gen {
        private final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        private final String name;

        Gen(String name) {
            this.name = name;
            cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        }

        Gen field(String fieldName, String desc) {
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, desc, null, null).visitEnd();
            return this;
        }

        /** @param refs pairs of line and internal class name */
        Gen method(String methodName, Object... refs) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, methodName, "()V", null, null);
            mv.visitCode();
            for (int i = 0; i < refs.length; i += 2) {
                Label l = new Label();
                mv.visitLabel(l);
                mv.visitLineNumber((Integer) refs[i], l);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitTypeInsn(Opcodes.CHECKCAST, (String) refs[i + 1]);
                mv.visitInsn(Opcodes.POP);
            }
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return this;
        }

        byte[] bytes() {
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static List<PolicyViolation> checkBytes(byte[]... classes) {
        return PolicyCheck.extensionPolicy().checkClasses(Arrays.asList(classes));
    }

    @Test
    public void testCoreClassIsNotAllowed() {
        List<PolicyViolation> vs = check("CoreUse");
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(Kind.NOT_ALLOWED, vs.get(0).kind());
        assertEquals("com.jitlogic.zorka.core.UtilLib", vs.get(0).target());
        assertEquals("method run()Ljava/lang/Object;", vs.get(0).location());
        assertTrue(vs.get(0).line() > 0);
    }

    @Test
    public void testServletAndJaxbAreNotAllowed() {
        List<PolicyViolation> vs = checkBytes(new Gen("gen/Web")
            .method("run", 3, "javax/servlet/ServletRequest", 4, "javax/xml/bind/JAXBContext").bytes());
        assertEquals(vs.toString(), 2, vs.size());
        assertEquals(Kind.NOT_ALLOWED, vs.get(0).kind());
        assertEquals("javax.servlet.ServletRequest", vs.get(0).target());
        assertEquals(3, vs.get(0).line());
        assertEquals(Kind.NOT_ALLOWED, vs.get(1).kind());
        assertEquals("javax.xml.bind.JAXBContext", vs.get(1).target());
        assertEquals(4, vs.get(1).line());
    }

    @Test
    public void testOwnClassesMayReferenceEachOther() {
        assertEquals(0, check("OwnA", "OwnB").size());
    }

    @Test
    public void testReferenceOutsideCheckedSetIsNotAllowed() {
        List<PolicyViolation> vs = check("OwnA");
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(Kind.NOT_ALLOWED, vs.get(0).kind());
        assertEquals(FIXTURES + "OwnB", vs.get(0).target());
    }

    @Test
    public void testTruncatedClassDoesNotJoinOwnSet() {
        byte[] b = fixture("OwnB");
        List<PolicyViolation> vs = checkBytes(fixture("OwnA"), Arrays.copyOf(b, b.length - 20));
        assertEquals(vs.toString(), 2, vs.size());
        assertEquals("#1", vs.get(0).className());
        assertEquals(Kind.UNREADABLE, vs.get(0).kind());
        assertEquals(FIXTURES + "OwnA", vs.get(1).className());
        assertEquals(Kind.NOT_ALLOWED, vs.get(1).kind());
        assertEquals(FIXTURES + "OwnB", vs.get(1).target());
    }

    @Test
    public void testGarbageIsUnreadable() {
        List<PolicyViolation> vs = checkBytes("not a class".getBytes(), fixture("ApiOnly"));
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(Kind.UNREADABLE, vs.get(0).kind());
        assertEquals("#0", vs.get(0).className());
        assertEquals(-1, vs.get(0).line());
    }

    @Test
    public void testAllowPrefix() {
        PolicyCheck strict = PolicyCheck.extensionPolicy();
        PolicyCheck relaxed = strict.allowPrefix("com.jitlogic.zorka.core.");
        List<byte[]> classes = Arrays.asList(fixture("CoreUse"));
        assertEquals(1, strict.checkClasses(classes).size());
        assertEquals(0, relaxed.checkClasses(classes).size());
        assertEquals("the original is not changed", 1, strict.checkClasses(classes).size());
    }

    @Test
    public void testSortOrderAndDeduplication() {
        byte[] b = new Gen("gen/B").method("m", 9, "javax/z/Z").bytes();
        byte[] a = new Gen("gen/A")
            .field("f", "Ljavax/z/Z;")
            .method("b", 20, "javax/z/Z", 10, "javax/z/Z")
            .method("a", 5, "javax/z/Z")
            .method("m", 30, "javax/b/B", 30, "javax/a/A", 20, "javax/z/Z")
            .bytes();
        List<PolicyViolation> vs = checkBytes(b, a);
        List<String> got = new ArrayList<String>();
        for (PolicyViolation v : vs) {
            got.add(v.toString());
        }
        assertEquals(Arrays.asList(
            "gen.A field f: not allowed javax.z.Z",
            "gen.A method a()V line 5: not allowed javax.z.Z",
            "gen.A method b()V line 10: not allowed javax.z.Z",
            "gen.A method m()V line 20: not allowed javax.z.Z",
            "gen.A method m()V line 30: not allowed javax.a.A",
            "gen.A method m()V line 30: not allowed javax.b.B",
            "gen.B method m()V line 9: not allowed javax.z.Z"), got);
    }

    /** Every reference kind of spec.md § Checked references, each with its own disallowed {@code x/*} type. */
    @Test
    public void testEveryReferenceKindIsChecked() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V11, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "gen/Kinds", null, "x/Super",
            new String[] {"x/Iface"});
        cw.visitField(Opcodes.ACC_PUBLIC, "f", "Lx/FieldType;", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "arr", "[[Lx/ArrField;", null, null).visitEnd();
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "m", "(Lx/Param;[Lx/ArrParam;I)Lx/Ret;", null,
            new String[] {"x/Thrown"}).visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "code", "()V", null, null);
        mv.visitCode();
        Label start = new Label();
        Label end = new Label();
        Label handler = new Label();
        mv.visitTryCatchBlock(start, end, handler, "x/Caught");
        mv.visitLabel(start);
        Handle lookupBsm = new Handle(Opcodes.H_INVOKESTATIC, "x/CondyBsm", "bsm",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;", false);
        Object[] ldc = {
            2, Type.getObjectType("x/LdcType"),
            3, Type.getType("[Lx/LdcArr;"),
            4, Type.getMethodType("(Lx/LdcMtArg;)Lx/LdcMtRet;"),
            5, new Handle(Opcodes.H_INVOKESTATIC, "x/LdcHandle", "h", "()V", false),
            6, new ConstantDynamic("cd", "Lx/CondyType;", lookupBsm, Type.getObjectType("x/CondyArg")),
        };
        for (int i = 0; i < ldc.length; i += 2) {
            line(mv, (Integer) ldc[i]);
            mv.visitLdcInsn(ldc[i + 1]);
        }
        line(mv, 7);
        mv.visitMultiANewArrayInsn("[[Lx/Multi;", 2);
        line(mv, 8);
        mv.visitFieldInsn(Opcodes.GETSTATIC, "x/GetStatic", "f", "I");
        line(mv, 9);
        mv.visitFieldInsn(Opcodes.PUTFIELD, "x/PutField", "f", "Lx/PutFieldType;");
        line(mv, 10);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "[Lx/CastArr;");
        line(mv, 11);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "[Lx/ArrOwner;", "clone", "()Ljava/lang/Object;", false);
        line(mv, 12);
        mv.visitInvokeDynamicInsn("run", "()Lx/IndyType;",
            new Handle(Opcodes.H_INVOKESTATIC, "x/IndyBsm", "bsm", "()V", false),
            Type.getMethodType("()V"), new Handle(Opcodes.H_INVOKESTATIC, "x/IndyImpl", "impl", "()V", false));
        line(mv, 13);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/security/SecureClassLoader", "loadClass",
            "(Ljava/lang/String;)Ljava/lang/Class;", false);
        line(mv, 14);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/net/URLClassLoader", "getURLs", "()[Ljava/net/URL;", false);
        String[] reflect = {"AccessibleObject", "Method", "Constructor"};
        for (int i = 0; i < reflect.length; i++) {
            line(mv, 15 + i);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/reflect/" + reflect[i], "setAccessible", "(Z)V",
                false);
        }
        line(mv, 18);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "[[Lsun/misc/Unsafe;");
        mv.visitLabel(end);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(handler);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(8, 8);
        mv.visitEnd();
        cw.visitEnd();

        List<String> got = new ArrayList<String>();
        for (PolicyViolation v : checkBytes(cw.toByteArray())) {
            got.add(v.toString());
        }
        String code = "gen.Kinds method code()V";
        String m = "gen.Kinds method m(Lx/Param;[Lx/ArrParam;I)Lx/Ret;";
        assertEquals(Arrays.asList(
            "gen.Kinds <header>: not allowed x.Iface",
            "gen.Kinds <header>: not allowed x.Super",
            "gen.Kinds field arr: not allowed x.ArrField",
            "gen.Kinds field f: not allowed x.FieldType",
            code + ": not allowed x.Caught",
            code + " line 2: not allowed x.LdcType",
            code + " line 3: not allowed x.LdcArr",
            code + " line 4: not allowed x.LdcMtArg",
            code + " line 4: not allowed x.LdcMtRet",
            code + " line 5: not allowed x.LdcHandle",
            code + " line 6: not allowed x.CondyArg",
            code + " line 6: not allowed x.CondyBsm",
            code + " line 6: not allowed x.CondyType",
            code + " line 7: not allowed x.Multi",
            code + " line 8: not allowed x.GetStatic",
            code + " line 9: not allowed x.PutField",
            code + " line 9: not allowed x.PutFieldType",
            code + " line 10: not allowed x.CastArr",
            code + " line 11: not allowed x.ArrOwner",
            code + " line 12: not allowed x.IndyBsm",
            code + " line 12: not allowed x.IndyImpl",
            code + " line 12: not allowed x.IndyType",
            code + " line 13: forbidden java.security.SecureClassLoader.loadClass",
            code + " line 14: forbidden java.net.URLClassLoader.getURLs",
            code + " line 15: forbidden java.lang.reflect.AccessibleObject.setAccessible",
            code + " line 16: forbidden java.lang.reflect.Method.setAccessible",
            code + " line 17: forbidden java.lang.reflect.Constructor.setAccessible",
            code + " line 18: forbidden sun.misc.Unsafe",
            m + ": not allowed x.ArrParam",
            m + ": not allowed x.Param",
            m + ": not allowed x.Ret",
            m + ": not allowed x.Thrown"), got);
    }

    private static void line(MethodVisitor mv, int line) {
        Label l = new Label();
        mv.visitLabel(l);
        mv.visitLineNumber(line, l);
    }

    // ---- invokedynamic call-site descriptor -----------------------------------------------------------------

    /**
     * A class {@code code()V} with one {@code invokedynamic} per call-site descriptor, at line 12 + index. Only the
     * call-site descriptors name the types under test: the bootstrap is {@code LambdaMetafactory.metafactory}, and
     * its arguments use {@code Object} and an own method. The class is never loaded, so the operand stack need not
     * match the descriptors.
     */
    private static byte[] indyClass(String internalName, String... callSiteDescriptors) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V11, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "code", "()V", null, null);
        mv.visitCode();
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                + "Ljava/lang/invoke/CallSite;", false);
        Handle impl = new Handle(Opcodes.H_INVOKESTATIC, internalName, "lambda$0", "()Ljava/lang/Object;", false);
        Type objectMethod = Type.getMethodType("()Ljava/lang/Object;");
        for (int i = 0; i < callSiteDescriptors.length; i++) {
            line(mv, 12 + i);
            mv.visitInvokeDynamicInsn("get", callSiteDescriptors[i], metafactory, objectMethod, impl, objectMethod);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(8, 8);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    public void testInvokeDynamicCallSiteDescriptorIsChecked() {
        List<String> got = new ArrayList<String>();
        for (PolicyViolation v : checkBytes(indyClass("gen/Indy", "(Lsun/misc/Unsafe;)Lx/IndyFn;"))) {
            got.add(v.toString());
        }
        assertEquals(Arrays.asList(
            "gen.Indy method code()V line 12: forbidden sun.misc.Unsafe",
            "gen.Indy method code()V line 12: not allowed x.IndyFn"), got);
    }

    @Test
    public void testInvokeDynamicWithAllowedTypesPasses() {
        List<PolicyViolation> vs = checkBytes(indyClass("gen/IndyOk",
            "()Lcom/jitlogic/zorka/api/SpyProcessor;", "(Ljava/lang/String;I)Ljava/lang/Runnable;"));
        assertTrue(vs.toString(), vs.isEmpty());
    }

    // ---- checkJar, checkDirectory ---------------------------------------------------------------------------

    private File jar(String... entriesAndFixtures) throws IOException {
        File f = tmp.newFile("ext.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < entriesAndFixtures.length; i += 2) {
                String entry = entriesAndFixtures[i];
                String src = entriesAndFixtures[i + 1];
                jos.putNextEntry(new JarEntry(entry));
                jos.write(src.startsWith("raw:") ? src.substring(4).getBytes() : fixture(src));
                jos.closeEntry();
            }
        }
        return f;
    }

    private static String entry(String fixture) {
        return (FIXTURES + fixture).replace('.', '/') + ".class";
    }

    @Test
    public void testCheckJarReadsClassEntriesOnly() throws IOException {
        File jar = jar(
            entry("ApiOnly"), "ApiOnly",
            "META-INF/versions/11/" + entry("ExitUse"), "ExitUse",
            "module-info.class", "raw:garbage",
            "META-INF/versions/11/module-info.class", "raw:garbage",
            "notes.txt", "raw:not a class");
        List<PolicyViolation> vs = PolicyCheck.extensionPolicy().checkJar(jar);
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals("java.lang.System.exit", vs.get(0).target());
    }

    @Test
    public void testCheckJarReportsUnreadableEntryPath() throws IOException {
        File jar = jar("com/acme/Broken.class", "raw:garbage");
        List<PolicyViolation> vs = PolicyCheck.extensionPolicy().checkJar(jar);
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(Kind.UNREADABLE, vs.get(0).kind());
        assertEquals("com/acme/Broken.class", vs.get(0).className());
    }

    @Test
    public void testCheckJarIgnoresSignatures() throws IOException {
        File jar = tamperedSignedJar(tmp.newFolder("signed"), "ApiOnly", "ExitUse");
        List<PolicyViolation> vs = PolicyCheck.extensionPolicy().checkJar(jar);
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(FIXTURES + "ExitUse", vs.get(0).className());
        assertEquals("java.lang.System.exit", vs.get(0).target());
    }

    @Test(expected = IOException.class)
    public void testCheckJarOfMissingFileFails() throws IOException {
        PolicyCheck.extensionPolicy().checkJar(new File(tmp.getRoot(), "missing.jar"));
    }

    @Test
    public void testCheckDirectoryFiltersByPrefix() throws IOException {
        File root = tmp.newFolder("classes");
        File dir = new File(root, FIXTURES.replace('.', '/'));
        assertTrue(dir.mkdirs());
        for (String name : new String[] {"ExitUse", "TimerUse", "ApiOnly"}) {
            try (FileOutputStream os = new FileOutputStream(new File(dir, name + ".class"))) {
                os.write(fixture(name));
            }
        }
        try (FileOutputStream os = new FileOutputStream(new File(root, "module-info.class"))) {
            os.write("garbage".getBytes());
        }
        PolicyCheck policy = PolicyCheck.extensionPolicy();
        assertEquals(2, policy.checkDirectory(root).size());
        assertEquals(2, policy.checkDirectory(root, FIXTURES).size());
        List<PolicyViolation> vs = policy.checkDirectory(root, FIXTURES + "Exit", "com.other.");
        assertEquals(vs.toString(), 1, vs.size());
        assertEquals(FIXTURES + "ExitUse", vs.get(0).className());
        assertEquals(0, policy.checkDirectory(root, "com.other.").size());
    }
}
