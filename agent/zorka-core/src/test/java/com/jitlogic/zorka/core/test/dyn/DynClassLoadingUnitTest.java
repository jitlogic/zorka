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

package com.jitlogic.zorka.core.test.dyn;

import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.common.util.AttrPath;
import com.jitlogic.zorka.common.util.PerClass;
import com.jitlogic.zorka.common.util.ReflectionCache;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.spy.plugins.AttrCopyProcessor;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.*;

/**
 * Dyn must not load application classes by name and must survive classes whose signatures cannot be resolved.
 */
public class DynClassLoadingUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final DynImpl dyn = new DynImpl(warnings::add);

    // ---- fake classes -----------------------------------------------------------------------------------------

    /** public class fake.Target { bar(); foo(missing.Type) } */
    private static byte[] targetBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "fake/Target", null, "java/lang/Object", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor bar = cw.visitMethod(Opcodes.ACC_PUBLIC, "bar", "()Ljava/lang/String;", null, null);
        bar.visitCode();
        bar.visitLdcInsn("bar");
        bar.visitInsn(Opcodes.ARETURN);
        bar.visitMaxs(0, 0);
        bar.visitEnd();

        MethodVisitor foo = cw.visitMethod(Opcodes.ACC_PUBLIC, "foo", "(Lmissing/Type;)V", null, null);
        foo.visitCode();
        foo.visitInsn(Opcodes.RETURN);
        foo.visitMaxs(0, 0);
        foo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    /** public class fake.Fine { public String bar() } */
    private static byte[] fineBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "fake/Fine", null, "java/lang/Object", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor bar = cw.visitMethod(Opcodes.ACC_PUBLIC, "bar", "()Ljava/lang/String;", null, null);
        bar.visitCode();
        bar.visitLdcInsn("fine");
        bar.visitInsn(Opcodes.ARETURN);
        bar.visitMaxs(0, 0);
        bar.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    /** public class fake.Glued { String bar(); void foo(missing.Type); missing.Ret baz() returning null } */
    private static byte[] gluedBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "fake/Glued", null, "java/lang/Object", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor bar = cw.visitMethod(Opcodes.ACC_PUBLIC, "bar", "()Ljava/lang/String;", null, null);
        bar.visitCode();
        bar.visitLdcInsn("bar");
        bar.visitInsn(Opcodes.ARETURN);
        bar.visitMaxs(0, 0);
        bar.visitEnd();

        MethodVisitor foo = cw.visitMethod(Opcodes.ACC_PUBLIC, "foo", "(Lmissing/Type;)V", null, null);
        foo.visitCode();
        foo.visitInsn(Opcodes.RETURN);
        foo.visitMaxs(0, 0);
        foo.visitEnd();

        MethodVisitor baz = cw.visitMethod(Opcodes.ACC_PUBLIC, "baz", "()Lmissing/Ret;", null, null);
        baz.visitCode();
        baz.visitInsn(Opcodes.ACONST_NULL);
        baz.visitInsn(Opcodes.ARETURN);
        baz.visitMaxs(0, 0);
        baz.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    public interface Viewed {
        String bar();

        Object baz();
    }

    public interface Barred {
        String bar();
    }

    // ---- glue ---------------------------------------------------------------------------------------------------

    @Test
    public void testGlueLoadsNoTypeOfTheReceiversSignatures() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type", "missing.Ret");
        Object target = loader.define("fake.Glued", gluedBytes()).getDeclaredConstructor().newInstance();

        Viewed v = dyn.as(Viewed.class, target);
        for (int i = 0; i < 3; i++) {
            assertEquals("bar", v.bar());
            assertNull(v.baz());
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
        assertFalse(v.getClass().getName(), java.lang.reflect.Proxy.isProxyClass(v.getClass()));
        assertEquals(0, loader.requestsFor("missing.Type"));
        assertEquals(0, loader.requestsFor("missing.Ret"));
        for (String r : loader.requests()) {
            assertTrue("unexpected class request " + r + " in " + loader.requests(),
                    r.startsWith("java.") || loader.definedNames().contains(r));
        }
    }

    // ---- redeploy -----------------------------------------------------------------------------------------------

    /** Defines a receiver class in a throwaway loader, glues and calls it; only a weak reference to the loader is kept. */
    private WeakReference<ClassLoader> glueInThrowawayLoader() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader());
        Object target = loader.define("fake.Fine", fineBytes()).getDeclaredConstructor().newInstance();
        Barred b = dyn.as(Barred.class, target);
        assertEquals("fine", b.bar());
        assertEquals("fine", b.bar());
        return new WeakReference<ClassLoader>(loader);
    }

    @Test
    public void testLoaderOfGluedReceiverIsCollectable() throws Exception {
        WeakReference<ClassLoader> ref = glueInThrowawayLoader();

        for (int i = 0; i < 20 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(50);
        }

        assertNull("the receiver's loader is still reachable from Dyn", ref.get());
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    /** Handles live as long as the agent: caching the last receiver class must not keep an undeployed application. */
    @Test
    public void testLoaderIsCollectableWhileHandlesThatCachedItAreHeld() throws Exception {
        DynView<Barred> view = dyn.view(Barred.class);
        DynView<Object> field = dyn.fieldView("absent");
        WeakReference<ClassLoader> ref = readInThrowawayLoader(view, field);

        for (int i = 0; i < 20 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(50);
        }

        assertNull("the receiver's loader is still reachable from a handle", ref.get());
        // the handles still work
        assertEquals("fine", view.of(new FineToo()).bar());
        assertNull(field.of(new FineToo()));
    }

    /** The same for paths, which the processors of the Modules hold, whether a step found a member or not. */
    @Test
    public void testLoaderIsCollectableWhilePathsThatCachedItAreHeld() throws Exception {
        AttrPath bar = AttrPath.of("bar");
        AttrPath absent = AttrPath.of("absent");
        WeakReference<ClassLoader> ref = readInThrowawayLoader(bar, absent);

        for (int i = 0; i < 20 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(50);
        }

        assertNull("the receiver's loader is still reachable from a path", ref.get());
        // the paths still work
        assertEquals("fine", bar.read(new FineToo()));
        assertNull(absent.read(new FineToo()));
    }

    private WeakReference<ClassLoader> readInThrowawayLoader(AttrPath bar, AttrPath absent) throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader());
        Object target = loader.define("fake.Fine", fineBytes()).getDeclaredConstructor().newInstance();
        for (int i = 0; i < 2; i++) {
            assertEquals("fine", bar.read(target));
            assertNull(absent.read(target));
        }
        return new WeakReference<ClassLoader>(loader);
    }

    public static class FineToo {
        public String bar() {
            return "fine";
        }
    }

    private WeakReference<ClassLoader> readInThrowawayLoader(DynView<Barred> view, DynView<Object> field) throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader());
        Object target = loader.define("fake.Fine", fineBytes()).getDeclaredConstructor().newInstance();
        for (int i = 0; i < 2; i++) {
            assertEquals("fine", view.of(target).bar());
            assertNull(field.of(target));
        }
        return new WeakReference<ClassLoader>(loader);
    }

    // ---- LinkageError -----------------------------------------------------------------------------------------

    @Test
    public void testSignatureWithMissingTypeIsALinkageMissWithOneWarning() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        Object target = loader.define("fake.Target", targetBytes()).getDeclaredConstructor().newInstance();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(target, "bar"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Target"));
        assertEquals("the signature type is resolved once and the failure cached", 1, loader.requestsFor("missing.Type"));
    }

    public interface Labelled {
        String label();
    }

    /**
     * public class fake.Partial extends fake.Fine implements Labelled { String label(); void foo(missing.Type) }: like
     * a client class of which one method names a type of an absent optional library.
     */
    private static byte[] partialBytes() {
        String labelled = Labelled.class.getName().replace('.', '/');
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "fake/Partial", null, "fake/Fine",
                new String[]{labelled});

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "fake/Fine", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor label = cw.visitMethod(Opcodes.ACC_PUBLIC, "label", "()Ljava/lang/String;", null, null);
        label.visitCode();
        label.visitLdcInsn("partial");
        label.visitInsn(Opcodes.ARETURN);
        label.visitMaxs(0, 0);
        label.visitEnd();

        MethodVisitor foo = cw.visitMethod(Opcodes.ACC_PUBLIC, "foo", "(Lmissing/Type;)V", null, null);
        foo.visitCode();
        foo.visitInsn(Opcodes.RETURN);
        foo.visitMaxs(0, 0);
        foo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    public void testMethodsOfReadableSupertypesAreCalledOnAClassWithMissingTypes() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        loader.define("fake.Fine", fineBytes());
        Object partial = loader.define("fake.Partial", partialBytes()).getDeclaredConstructor().newInstance();

        for (int i = 0; i < 3; i++) {
            assertEquals("partial", dyn.call(partial, "label"));
            assertEquals("fine", dyn.call(partial, "bar"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    private static Object newPartial(RecordingClassLoader loader) throws Exception {
        loader.define("fake.Fine", fineBytes());
        return loader.define("fake.Partial", partialBytes()).getDeclaredConstructor().newInstance();
    }

    @Test
    public void testGettersOfReadableSupertypesAreReadOnAClassWithMissingTypes() throws Exception {
        Object partial = newPartial(new RecordingClassLoader(getClass().getClassLoader(), "missing.Type"));

        for (int i = 0; i < 3; i++) {
            assertEquals("partial", dyn.get(partial, "label"));
            assertEquals("fine", dyn.get(partial, "bar"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testPropertyOfNoReadableSupertypeGivesOneWarning() throws Exception {
        Object partial = newPartial(new RecordingClassLoader(getClass().getClassLoader(), "missing.Type"));

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(partial, "size"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Partial"));
    }

    @Test
    public void testPathViewOfNoReadableSupertypeGivesTheOneWarningOfGet() throws Exception {
        Object partial = newPartial(new RecordingClassLoader(getClass().getClassLoader(), "missing.Type"));
        DynView<Object> size = dyn.pathView("size");
        DynView<Object> label = dyn.pathView("label");

        for (int i = 0; i < 3; i++) {
            assertNull(size.of(partial));
            assertNull(dyn.get(partial, "size"));
            assertEquals("partial", label.of(partial));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Partial"));
    }

    @Test
    public void testGetterOfNoReadableSupertypeGivesOneWarning() throws Exception {
        Object partial = newPartial(new RecordingClassLoader(getClass().getClassLoader(), "missing.Type"));

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(partial, "size()"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Partial"));
    }

    @Test
    public void testPropertyOfAClassReceiverWithMissingTypesGivesOneWarning() throws Exception {
        Class<?> partial = newPartial(new RecordingClassLoader(getClass().getClassLoader(), "missing.Type")).getClass();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(partial, "size"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Partial"));
    }

    /** A subclass of fake.Partial with a public constructor and, when {@code bar} is given, {@code public String bar()}. */
    private static byte[] partialSubclassBytes(String name, int access, String bar) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, access | Opcodes.ACC_SUPER, name, null, "fake/Partial", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "fake/Partial", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        if (bar != null) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "bar", "()Ljava/lang/String;", null, null);
            mv.visitCode();
            mv.visitLdcInsn(bar);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    public void testGettersAreReadBelowAClassWithMissingTypes() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        newPartial(loader);
        Object leaf = loader.define("fake.Leaf", partialSubclassBytes("fake/Leaf", Opcodes.ACC_PUBLIC, null))
                .getDeclaredConstructor().newInstance();

        for (int i = 0; i < 3; i++) {
            assertEquals("partial", dyn.get(leaf, "label"));
            assertEquals("fine", dyn.get(leaf, "bar"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testGetterOfANonPublicClassBelowAClassWithMissingTypesIsRead() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        newPartial(loader);
        java.lang.reflect.Constructor<?> constructor = loader
                .define("fake.Hidden", partialSubclassBytes("fake/Hidden", 0, "hidden")).getDeclaredConstructor();
        constructor.setAccessible(true);
        Object hidden = constructor.newInstance();

        for (int i = 0; i < 3; i++) {
            assertEquals("hidden", dyn.get(hidden, "bar"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    /**
     * public class {name} extends {superName} { private missing.Type size; public void foo(missing.Type) }: neither the
     * methods nor the fields can be listed.
     */
    private static byte[] unlistableBytes(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, null);

        cw.visitField(Opcodes.ACC_PRIVATE, "size", "Lmissing/Type;", null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor foo = cw.visitMethod(Opcodes.ACC_PUBLIC, "foo", "(Lmissing/Type;)V", null, null);
        foo.visitCode();
        foo.visitInsn(Opcodes.RETURN);
        foo.visitMaxs(0, 0);
        foo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Object newBoth() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(
                DynClassLoadingUnitTest.class.getClassLoader(), "missing.Type");
        loader.define("fake.Fine", fineBytes());
        return loader.define("fake.Both", unlistableBytes("fake/Both", "fake/Fine"))
                .getDeclaredConstructor().newInstance();
    }

    @Test
    public void testPropertyWithAFieldOfTheMissingTypeGivesOneWarning() throws Exception {
        Object both = newBoth();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(both, "size"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Both"));
    }

    @Test
    public void testPropertyOfAClassReceiverWithAFieldOfTheMissingTypeGivesOneWarning() throws Exception {
        Class<?> both = newBoth().getClass();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(both, "size"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("fake.Both"));
    }

    public static class WithStatic {
        public static String kind() {
            return "static";
        }
    }

    @Test
    public void testStaticGetterOfAReadableSuperclassIsReadOnAClassWithMissingTypes() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        Object heir = loader
                .define("fake.Heir", unlistableBytes("fake/Heir", WithStatic.class.getName().replace('.', '/')))
                .getDeclaredConstructor().newInstance();

        for (int i = 0; i < 3; i++) {
            assertEquals("static", dyn.get(heir, "kind"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testClassWithResolvableSignaturesWorksThroughTheSameLoader() throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader(getClass().getClassLoader(), "missing.Type");
        Object fine = loader.define("fake.Fine", fineBytes()).getDeclaredConstructor().newInstance();

        for (int i = 0; i < 3; i++) {
            assertEquals("fine", dyn.call(fine, "bar"));
        }

        assertTrue(warnings.toString(), warnings.isEmpty());
        assertEquals(0, loader.requestsFor("missing.Type"));
    }

    // ---- no class lookups by name in the code of Dyn -------------------------------------------------------------

    /**
     * Allowed lookups as {@code caller-method calls callee}: only the parent delegation of the glue loader, so a
     * lookup by name anywhere else in the code of Dyn fails the scan.
     */
    private static final Set<String> ALLOWED = new HashSet<String>(Arrays.asList(
            "com/jitlogic/zorka/core/dyn/GlueLoader.loadClass(Ljava/lang/String;Z)Ljava/lang/Class;"
                    + " calls java/lang/ClassLoader.loadClass(Ljava/lang/String;Z)Ljava/lang/Class;"));

    private static boolean isClassLookup(String owner, String name) {
        return ("java/lang/Class".equals(owner) && "forName".equals(name))
                || "loadClass".equals(name) || "findSystemClass".equals(name);
    }

    private static List<String> lookups(byte[] classBytes, Set<String> innerNames, String innerPrefix) {
        final List<String> found = new ArrayList<String>();
        new ClassReader(classBytes).accept(new ClassVisitor(Opcodes.ASM9) {
            private String self;

            @Override
            public void visit(int version, int access, String name, String sig, String superName, String[] ifaces) {
                self = name;
            }

            @Override
            public void visitInnerClass(String name, String outer, String inner, int access) {
                if (innerNames != null && name.startsWith(innerPrefix)) {
                    innerNames.add(name);
                }
            }

            @Override
            public MethodVisitor visitMethod(final int access, final String mname, final String mdesc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String d, boolean itf) {
                        String site = self + "." + mname + mdesc + " calls " + owner + "." + name + d;
                        if (isClassLookup(owner, name) && !ALLOWED.contains(site)) {
                            found.add(site);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found;
    }

    private static byte[] read(Class<?> anchor, String internalName) throws IOException {
        try (InputStream is = anchor.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(internalName + " not found as a resource", is);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = is.read(buf)) > 0; ) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** Class lookups by name found in {@code anchor} and its nested classes; {@code seen} gets the classes read. */
    private static List<String> scanWithNested(Class<?> anchor, Set<String> seen) throws IOException {
        List<String> found = new ArrayList<String>();
        String root = anchor.getName().replace('.', '/');
        ArrayDeque<String> queue = new ArrayDeque<String>();
        queue.add(root);
        while (!queue.isEmpty()) {
            String name = queue.poll();
            if (seen.add(name)) {
                Set<String> inner = new HashSet<String>();
                found.addAll(lookups(read(anchor, name), inner, root + "$"));
                queue.addAll(inner);
            }
        }
        return found;
    }

    /** Class lookups by name found in the whole {@code com/jitlogic/zorka/core/dyn} directory, in ReflectionCache, PerClass and AttrPath. */
    private static List<String> scanDynClasses() throws Exception {
        List<String> found = new ArrayList<String>();

        File root = new File(DynImpl.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue("code source of DynImpl is a directory: " + root, root.isDirectory());
        Path dir = Paths.get(root.getPath(), "com", "jitlogic", "zorka", "core", "dyn");
        List<Path> classes;
        try (Stream<Path> s = Files.walk(dir)) {
            classes = s.filter(p -> p.toString().endsWith(".class")).collect(Collectors.toList());
        }
        assertTrue("scan covers DynImpl", classes.contains(dir.resolve("DynImpl.class")));
        assertTrue("scan covers GlueLoader", classes.contains(dir.resolve("GlueLoader.class")));
        for (Path p : classes) {
            found.addAll(lookups(Files.readAllBytes(p), null, null));
        }

        Set<String> seen = new HashSet<String>();
        found.addAll(scanWithNested(ReflectionCache.class, seen));
        assertTrue("scan covers the nested classes of ReflectionCache: " + seen, seen.size() > 1);

        found.addAll(scanWithNested(PerClass.class, seen));
        found.addAll(scanWithNested(AttrPath.class, seen));

        seen.clear();
        found.addAll(scanWithNested(AttrCopyProcessor.class, seen));
        assertTrue("scan covers AttrCopyProcessor: " + seen, seen.contains(AttrCopyProcessor.class.getName().replace('.', '/')));
        return found;
    }

    @Test
    public void testDynCodeDoesNotLookUpClassesByName() throws Exception {
        assertEquals(new ArrayList<String>(), scanDynClasses());
    }

    /** Guard of the scan: it must see a lookup when there is one. */
    @SuppressWarnings("unused")
    private static class LooksUpByName {
        Object a() throws Exception {
            return Class.forName("java.lang.String");
        }

        Object b(ClassLoader l) throws Exception {
            return l.loadClass("java.lang.String");
        }
    }

    @Test
    public void testScanFindsClassLookups() throws Exception {
        List<String> found = lookups(read(getClass(), LooksUpByName.class.getName().replace('.', '/')), null, null);

        assertEquals(found.toString(), 2, found.size());
    }
}
