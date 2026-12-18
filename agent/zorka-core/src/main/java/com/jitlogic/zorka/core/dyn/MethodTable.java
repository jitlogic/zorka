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


package com.jitlogic.zorka.core.dyn;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Public instance methods of one class or interface, read from its class file: names and descriptors only, so no
 * type of any signature gets loaded. Empty for classes that cannot or must not be called from glue: non-public
 * ones, JDK internals ({@code sun.*}, {@code com.sun.*}, {@code jdk.*}), those whose bytes cannot be read.
 * Holds strings only, so a cached table never keeps an application class alive.
 */
final class MethodTable {

    /** One method: where it is declared and how to call it. */
    static final class Entry {
        final String owner;
        final boolean ownerIsInterface;
        final String name;
        final String desc;
        final int arity;
        /** Compiler-generated bridge (covariant return or visibility), not written in the source. */
        final boolean bridge;

        Entry(String owner, boolean ownerIsInterface, String name, String desc, boolean bridge) {
            this.owner = owner;
            this.ownerIsInterface = ownerIsInterface;
            this.name = name;
            this.desc = desc;
            this.arity = Type.getArgumentTypes(desc).length;
            this.bridge = bridge;
        }
    }

    private static final MethodTable EMPTY = new MethodTable(Collections.<Entry>emptyList());

    private static final ClassLoader PLATFORM = ClassLoader.getSystemClassLoader().getParent();

    private static final ClassValue<MethodTable> TABLES = new ClassValue<MethodTable>() {
        @Override
        protected MethodTable computeValue(Class<?> c) {
            return read(c);
        }
    };

    private final List<Entry> entries;

    private MethodTable(List<Entry> entries) {
        this.entries = entries;
    }

    static MethodTable of(Class<?> c) {
        return TABLES.get(c);
    }

    /** Methods called {@code name} with {@code arity} parameters, in class-file order. */
    List<Entry> find(String name, int arity) {
        List<Entry> r = new ArrayList<Entry>(2);
        for (Entry e : entries) {
            if (e.arity == arity && e.name.equals(name)) {
                r.add(e);
            }
        }
        return r;
    }

    private static MethodTable read(Class<?> c) {
        String n = c.getName();
        ClassLoader l = c.getClassLoader();
        boolean system = l == null || l == PLATFORM;
        if (c.isArray() || c.isPrimitive() || system && (n.startsWith("sun.") || n.startsWith("com.sun.")
                || n.startsWith("jdk."))) {
            return EMPTY;
        }
        String res = n.replace('.', '/') + ".class";
        try (InputStream is = l != null ? l.getResourceAsStream(res) : ClassLoader.getSystemResourceAsStream(res)) {
            if (is == null) {
                return EMPTY;
            }
            final List<Entry> entries = new ArrayList<Entry>();
            ClassReader cr = new ClassReader(is);
            if ((cr.getAccess() & Opcodes.ACC_PUBLIC) == 0) {
                return EMPTY;
            }
            final String self = cr.getClassName();
            final boolean itf = (cr.getAccess() & Opcodes.ACC_INTERFACE) != 0;
            cr.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                    if ((access & Opcodes.ACC_PUBLIC) != 0 && (access & Opcodes.ACC_STATIC) == 0
                            && name.charAt(0) != '<') {
                        entries.add(new Entry(self, itf, name, desc, (access & Opcodes.ACC_BRIDGE) != 0));
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return new MethodTable(entries);
        } catch (Exception | LinkageError e) {
            return EMPTY;
        }
    }
}
