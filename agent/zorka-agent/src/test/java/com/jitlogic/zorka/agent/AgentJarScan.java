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

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Finds method references of a jar whose kind (Methodref or InterfaceMethodref) disagrees with the owner being
 * a class or an interface of the same jar. The JVM rejects such a class (IncompatibleClassChangeError) when it
 * first links the reference. An old ASM in a relocation tool can write a MethodHandle to an interface method as Methodref.
 */
final class AgentJarScan {

    private static final String[] REF_KINDS = {
            "?", "REF_getField", "REF_getStatic", "REF_putField", "REF_putStatic", "REF_invokeVirtual",
            "REF_invokeStatic", "REF_invokeSpecial", "REF_newInvokeSpecial", "REF_invokeInterface"};

    private AgentJarScan() {
    }

    /** @return one line per violation (class, method, reference, owner), empty when the jar is consistent. */
    static List<String> violations(File jar) throws IOException {
        List<String> violations = new ArrayList<String>();
        try (JarFile jf = new JarFile(jar)) {
            Map<String, Boolean> interfaces = new HashMap<String, Boolean>();
            for (JarEntry e : classEntries(jf)) {
                ClassReader cr = new ClassReader(read(jf, e));
                interfaces.put(cr.getClassName(), (cr.getAccess() & Opcodes.ACC_INTERFACE) != 0);
            }
            for (JarEntry e : classEntries(jf)) {
                new ClassReader(read(jf, e)).accept(new Scanner(interfaces, violations), 0);
            }
        }
        return violations;
    }

    private static List<JarEntry> classEntries(JarFile jf) {
        List<JarEntry> entries = new ArrayList<JarEntry>();
        for (Enumeration<JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
            JarEntry e = en.nextElement();
            String name = e.getName();
            if (name.endsWith(".class") && !name.startsWith("META-INF/") && !name.equals("module-info.class")) {
                entries.add(e);
            }
        }
        return entries;
    }

    private static byte[] read(JarFile jf, JarEntry e) throws IOException {
        try (InputStream is = jf.getInputStream(e)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private static final class Scanner extends ClassVisitor {

        private final Map<String, Boolean> interfaces;
        private final List<String> violations;
        private String className;

        Scanner(Map<String, Boolean> interfaces, List<String> violations) {
            super(Opcodes.ASM9);
            this.interfaces = interfaces;
            this.violations = violations;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] ifaces) {
            className = name;
        }

        @Override
        public MethodVisitor visitMethod(int access, final String name, final String desc, String signature,
                                         String[] exceptions) {
            final String where = className + "." + name + desc;
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String mname, String mdesc, boolean itf) {
                    check(where, "invoke opcode " + opcode, owner, mname, mdesc, itf);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof Handle) {
                        handle(where, (Handle) value);
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String n, String d, Handle bsm, Object... args) {
                    handle(where, bsm);
                    for (Object arg : args) {
                        if (arg instanceof Handle) {
                            handle(where, (Handle) arg);
                        }
                    }
                }
            };
        }

        private void handle(String where, Handle h) {
            int tag = h.getTag();
            if (tag >= Opcodes.H_INVOKEVIRTUAL && tag <= Opcodes.H_INVOKEINTERFACE) {
                check(where, REF_KINDS[tag], h.getOwner(), h.getName(), h.getDesc(), h.isInterface());
            }
        }

        private void check(String where, String kind, String owner, String name, String desc, boolean itf) {
            Boolean ownerIsInterface = interfaces.get(owner);
            if (ownerIsInterface != null && ownerIsInterface != itf) {
                violations.add(where + ": " + kind + " " + owner + "." + name + desc + " is "
                        + (itf ? "InterfaceMethodref" : "Methodref") + " but " + owner + " is "
                        + (ownerIsInterface ? "an interface" : "a class"));
            }
        }
    }
}
