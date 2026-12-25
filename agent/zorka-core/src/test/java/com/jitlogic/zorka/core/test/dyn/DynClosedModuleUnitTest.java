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
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.ModuleVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Dyn on classes of a module which does not open its package: getters of a non-public class cannot be made accessible.
 */
public class DynClosedModuleUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final DynImpl dyn = new DynImpl(warnings::add);

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private ClassLoader closed;

    // ---- fake module ------------------------------------------------------------------------------------------

    /** module closed { requires java.base; exports closed; } */
    private static byte[] moduleBytes() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V9, Opcodes.ACC_MODULE, "module-info", null, null, null);
        ModuleVisitor mv = cw.visitModule("closed", 0, null);
        mv.visitRequire("java.base", Opcodes.ACC_MANDATED, null);
        mv.visitPackage("closed");
        mv.visitExport("closed", 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A class in package closed, with a public constructor which sets {@code size} (if any) to "value". */
    private static ClassWriter classWriter(String name, int access, String superName, Integer sizeField) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V9, access | Opcodes.ACC_SUPER, name, null, superName, null);
        if (sizeField != null) {
            cw.visitField(sizeField, "size", "Ljava/lang/String;", null, null).visitEnd();
        }

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        if (sizeField != null) {
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitLdcInsn("value");
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "size", "Ljava/lang/String;");
        }
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        return cw;
    }

    /** A non-public class with public String methods of the given names. */
    private static byte[] baseBytes(String name, String... getters) {
        ClassWriter cw = classWriter(name, 0, "java/lang/Object", null);
        for (String getter : getters) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, getter, "()Ljava/lang/String;", null, null);
            mv.visitCode();
            mv.visitLdcInsn(getter);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * A public class with a String field {@code size} and, when {@code missingType}, {@code void foo(missing.Type)}:
     * the module has no such type, so its public methods cannot be listed.
     */
    private static byte[] leafBytes(String name, String superName, int sizeField, boolean missingType) {
        ClassWriter cw = classWriter(name, Opcodes.ACC_PUBLIC, superName, sizeField);
        if (missingType) {
            MethodVisitor foo = cw.visitMethod(Opcodes.ACC_PUBLIC, "foo", "(Lmissing/Type;)V", null, null);
            foo.visitCode();
            foo.visitInsn(Opcodes.RETURN);
            foo.visitMaxs(0, 0);
            foo.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void write(File dir, String name, byte[] bytes) throws IOException {
        File file = new File(dir, name + ".class");
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), bytes);
    }

    @Before
    public void defineClosedModule() throws Exception {
        File dir = tmp.newFolder("closed");
        write(dir, "module-info", moduleBytes());
        write(dir, "closed/Base", baseBytes("closed/Base", "getSize", "size"));
        write(dir, "closed/Two", leafBytes("closed/Two", "closed/Base", Opcodes.ACC_PUBLIC, true));
        write(dir, "closed/Base3", baseBytes("closed/Base3", "getSize", "isSize", "size"));
        write(dir, "closed/Three", leafBytes("closed/Three", "closed/Base3", Opcodes.ACC_PRIVATE, true));
        write(dir, "closed/Whole", leafBytes("closed/Whole", "closed/Base3", Opcodes.ACC_PRIVATE, false));

        Configuration configuration = ModuleLayer.boot().configuration()
                .resolve(ModuleFinder.of(dir.toPath()), ModuleFinder.of(), Collections.singleton("closed"));
        closed = ModuleLayer.boot()
                .defineModulesWithOneLoader(configuration, ClassLoader.getSystemClassLoader())
                .findLoader("closed");
    }

    private Object instance(String name) throws Exception {
        return closed.loadClass(name).getDeclaredConstructor().newInstance();
    }

    // ---- at most one warning per class and property -------------------------------------------------------------

    private void assertOneWarning(String... parts) {
        assertEquals(warnings.toString(), 1, warnings.size());
        for (String part : parts) {
            assertTrue(warnings.get(0), warnings.get(0).contains(part));
        }
    }

    @Test
    public void testTwoInaccessibleGettersOnAClassWithMissingTypesGiveOneWarning() throws Exception {
        Object two = instance("closed.Two");

        assertEquals("value", dyn.get(two, "size"));
        assertOneWarning("getSize()", "closed.Two");

        for (int i = 0; i < 2; i++) {
            assertEquals("value", dyn.get(two, "size"));
        }
        assertOneWarning("getSize()", "closed.Two");
    }

    @Test
    public void testTwoInaccessibleGettersOfAClassReceiverGiveOneWarning() throws Exception {
        Class<?> two = instance("closed.Two").getClass();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(two, "size"));
        }

        assertOneWarning("getSize()", "closed.Two");
    }

    @Test
    public void testThreeInaccessibleGettersAndFieldOnAClassWithMissingTypesGiveOneWarning() throws Exception {
        Object three = instance("closed.Three");

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(three, "size"));
        }

        assertOneWarning("getSize()", "closed.Three");
    }

    @Test
    public void testThreeInaccessibleGettersAndFieldGiveOneWarning() throws Exception {
        Object whole = instance("closed.Whole");

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(whole, "size"));
        }

        assertOneWarning("getSize()", "closed.Whole");
    }

    @Test
    public void testHandlesOfAPathWarnOnceTogetherWithGet() throws Exception {
        Object two = instance("closed.Two");
        DynView<Object> one = dyn.pathView("size");
        DynView<Object> other = dyn.pathView("size");

        for (int i = 0; i < 3; i++) {
            assertEquals("value", one.of(two));
            assertEquals("value", other.of(two));
            assertEquals("value", dyn.get(two, "size"));
        }
        assertOneWarning("getSize()", "closed.Two");

        warnings.clear();
        for (int i = 0; i < 3; i++) {
            assertNull(one.of(instance("closed.Three")));
        }
        assertOneWarning("getSize()", "closed.Three");
    }

    @Test
    public void testExplicitGetterAfterThePropertyGivesItsOwnWarning() throws Exception {
        Object two = instance("closed.Two");

        dyn.get(two, "size");
        assertNull(dyn.get(two, "size()"));
        assertNull(dyn.get(two, "size()"));

        assertEquals(warnings.toString(), 2, warnings.size());
        assertTrue(warnings.get(1), warnings.get(1).contains("method size() of closed.Two"));
    }
}
