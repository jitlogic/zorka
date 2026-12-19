/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * ZORKA is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * ZORKA is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * ZORKA. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Assume;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

/**
 * Class files of the newest Java release go through the transformer: frames are computed against JDK class files
 * (which are of the newest major themselves on a new JDK), and a class newer than ASM reads is left alone.
 */
public class ClassFileV25UnitTest extends BytecodeInstrumentationFixture {

    private static final String TARGET = "v25.Target";

    /** Exposes defineClass; fresh instance per test, so JDK class bytes are read by the resolver, not found loaded. */
    private static class DefiningLoader extends ClassLoader {
        DefiningLoader() {
            super(ClassLoader.getSystemClassLoader());
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    /** Class v25.Target with 'static Object pick(boolean)' that merges ArrayList and LinkedList into one local. */
    private static byte[] generateTarget(int version) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(version, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "v25/Target", null, "java/lang/Object", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "pick",
                "(Z)Ljava/lang/Object;", null, null);
        mv.visitCode();
        Label other = new Label(), join = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitJumpInsn(Opcodes.IFEQ, other);
        newInto(mv, "java/util/ArrayList");
        mv.visitJumpInsn(Opcodes.GOTO, join);
        mv.visitLabel(other);
        newInto(mv, "java/util/LinkedList");
        mv.visitLabel(join);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void newInto(MethodVisitor mv, String type) {
        mv.visitTypeInsn(Opcodes.NEW, type);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, type, "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ASTORE, 1);
    }

    private static int major(byte[] bytes) {
        return ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
    }

    private void addProbe() {
        engine.add(spy.instance("x").onEnter(spy.fetchTime("E0"))
                .include(spy.byMethod(TARGET, "pick")));
    }

    @Test
    public void testTransformsV25ClassWithJdkTypeMerge() throws Exception {
        byte[] original = generateTarget(Opcodes.V25);
        assertEquals(69, major(original));
        addProbe();

        byte[] transformed = engine.transform(new DefiningLoader(), "v25/Target", null, null, original);

        assertNotNull("class with a matching probe should be transformed", transformed);
        assertEquals("major version is kept", 69, major(transformed));
        StringWriter out = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(transformed), new DefiningLoader(), false, new PrintWriter(out));
        assertEquals("verifier should report nothing", "", out.toString());
    }

    @Test
    public void testRunsTransformedV25Class() throws Exception {
        Assume.assumeTrue("needs a runtime that loads major 69", javaSpecVersion() >= 25);
        addProbe();
        DefiningLoader loader = new DefiningLoader();

        byte[] transformed = engine.transform(loader, "v25/Target", null, null, generateTarget(Opcodes.V25));
        assertNotNull(transformed);
        Method pick = loader.define(TARGET, transformed).getMethod("pick", boolean.class);

        assertEquals(java.util.LinkedList.class, pick.invoke(null, false).getClass());
        assertEquals("probe should submit exactly one record", 1, submitter.size());
    }

    @Test
    public void testReturnsNullAboveNewestAsmVersion() throws Exception {
        addProbe();
        byte[] supported = generateTarget(Opcodes.V25);
        assertNotNull("same class at a supported major is transformed (so null below is not a non-match)",
                engine.transform(new DefiningLoader(), "v25/Target", null, null, supported));

        byte[] tooNew = generateTarget(Opcodes.V25);
        int newest = newestAsmMajor() + 1;
        tooNew[6] = (byte) (newest >> 8);
        tooNew[7] = (byte) newest;

        assertNull("class newer than ASM reads is left untransformed",
                engine.transform(new DefiningLoader(), "v25/Target", null, null, tooNew));
    }

    /** Highest major among the Opcodes.V* constants of the ASM on the classpath. */
    private static int newestAsmMajor() throws Exception {
        int max = 0;
        for (Field f : Opcodes.class.getFields()) {
            if (f.getName().matches("V\\d+") && f.getType() == int.class) {
                max = Math.max(max, f.getInt(null) & 0xffff);
            }
        }
        return max;
    }

    private static int javaSpecVersion() {
        String v = System.getProperty("java.specification.version");
        return Integer.parseInt(v.startsWith("1.") ? v.substring(2) : v);
    }
}
