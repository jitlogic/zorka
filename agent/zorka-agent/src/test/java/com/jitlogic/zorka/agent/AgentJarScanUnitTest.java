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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.agent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.*;

public class AgentJarScanUnitTest implements Opcodes {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] iface() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V1_8, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, "p/I", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "m", "()V", null, null);
        mv.visitCode();
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Class p/C with methods: handle(itf) (ldc Handle), call(itf), lambda(itf) (invokedynamic with the Handle as
     * a bootstrap argument, the way a lambda's implementation method is referenced), jdk(): the owner of the last
     * is a JDK interface.
     */
    private static byte[] clazz(boolean itf) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V1_8, ACC_PUBLIC, "p/C", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "handle", "()V", null, null);
        mv.visitCode();
        mv.visitLdcInsn(new Handle(H_INVOKESTATIC, "p/I", "m", "()V", itf));
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "call", "()V", null, null);
        mv.visitCode();
        mv.visitMethodInsn(INVOKESTATIC, "p/I", "m", "()V", itf);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "lambda", "()V", null, null);
        mv.visitCode();
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;", metafactory, Type.getType("()V"),
                new Handle(H_INVOKESTATIC, "p/I", "m", "()V", itf), Type.getType("()V"));
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "jdk", "(Ljava/lang/Runnable;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Runnable", "run", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private File jar(boolean itf) throws IOException {
        File f = tmp.newFile();
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(f))) {
            jos.putNextEntry(new JarEntry("p/I.class"));
            jos.write(iface());
            jos.putNextEntry(new JarEntry("p/C.class"));
            jos.write(clazz(itf));
        }
        return f;
    }

    @Test
    public void testReportsHandleCallAndLambdaOfInterfaceMethodAsMethodref() throws Exception {
        List<String> v = AgentJarScan.violations(jar(false));
        assertEquals(v.toString(), 3, v.size());
        assertTrue(v.toString(), v.get(0).contains("p/C.handle()V") && v.get(0).contains("REF_invokeStatic")
                && v.get(0).contains("p/I.m()V") && v.get(0).contains("is Methodref but p/I is an interface"));
        assertTrue(v.toString(), v.get(1).contains("p/C.call()V") && v.get(1).contains("p/I.m()V"));
        assertTrue(v.toString(), v.get(2).contains("p/C.lambda()V") && v.get(2).contains("REF_invokeStatic")
                && v.get(2).contains("p/I.m()V") && v.get(2).contains("is Methodref but p/I is an interface"));
    }

    @Test
    public void testConsistentJarHasNoViolations() throws Exception {
        assertEquals(0, AgentJarScan.violations(jar(true)).size());
    }
}
