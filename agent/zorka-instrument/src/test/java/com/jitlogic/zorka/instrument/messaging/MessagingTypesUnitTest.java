package com.jitlogic.zorka.instrument.messaging;

import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MessagingTypesUnitTest {

    @Test
    public void aClassItsSuperclassesAndTheirInterfacesMatchByName() {
        Object l = new ArrayList<String>();
        assertTrue(MessagingTypes.isA(l, "java.util.ArrayList"));
        assertTrue(MessagingTypes.isA(l, "java.util.AbstractList"));
        assertTrue("an interface of an interface", MessagingTypes.isA(l, "java.util.Collection"));
        assertTrue("an interface of a superclass", MessagingTypes.isA(l, "java.lang.Iterable"));
    }

    @Test
    public void otherNamesAndNullDoNotMatch() {
        assertFalse(MessagingTypes.isA(new ArrayList<String>(), "java.util.Map"));
        assertFalse(MessagingTypes.isA(null, "java.lang.Object"));
    }

    /** An interface of an application, for a {@link Proxy} and for two loaders. */
    public interface Named extends Comparable<Object> {
    }

    public static class Impl implements Named {
        @Override
        public int compareTo(Object o) {
            return 0;
        }
    }

    @Test
    public void aTypeAnswersAsIsADoesEveryTime() {
        Object proxy = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Named.class},
            (p, m, a) -> null);
        String named = Named.class.getName();
        String[] names = {"java.util.ArrayList", "java.util.AbstractList", "java.util.Collection", "java.lang.Iterable",
            "java.util.Map", "java.lang.Object", "java.lang.Comparable", "java.lang.reflect.Proxy", named,
            Impl.class.getName(), "no.such.Type"};
        Object[] objects = {new ArrayList<String>(), new Impl(), proxy, new Object(), "s", new int[0], null};
        for (String name : names) {
            MessagingTypes.Type type = MessagingTypes.type(name);
            assertEquals(name, type.name());
            for (Object o : objects) {
                String what = name + " " + (o != null ? o.getClass() : null);
                assertEquals(what, MessagingTypes.isA(o, name), type.is(o));
                assertEquals("again: " + what, MessagingTypes.isA(o, name), type.is(o));
            }
        }
        assertTrue(MessagingTypes.type(named).is(proxy));
        assertTrue("a super-interface", MessagingTypes.type("java.lang.Comparable").is(proxy));
        assertFalse(MessagingTypes.type("java.lang.Object").is(null));
    }

    /** Defines {@code Impl} itself, over a parent without {@code Named} when {@code bare} (then a class of that name only). */
    private static final class Loader extends ClassLoader {
        private final boolean bare;

        Loader(boolean bare) {
            super(null);
            this.bare = bare;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] b = bare ? emptyClass(name) : read(name);
            return defineClass(name, b, 0, b.length);
        }

        private static byte[] read(String name) throws ClassNotFoundException {
            try (InputStream is = MessagingTypesUnitTest.class.getClassLoader()
                .getResourceAsStream(name.replace('.', '/') + ".class")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (int b = is.read(); b >= 0; b = is.read()) {
                    out.write(b);
                }
                return out.toByteArray();
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }

        private static byte[] emptyClass(String name) {
            ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name.replace('.', '/'), null, "java/lang/Object", null);
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    @Test
    public void classesOfOneNameInTwoLoadersAreAnsweredApart() throws Exception {
        MessagingTypes.Type named = MessagingTypes.type(Named.class.getName());
        Object full = new Loader(false).loadClass(Impl.class.getName()).getDeclaredConstructor().newInstance();
        Object bare = new Loader(true).loadClass(Impl.class.getName()).getDeclaredConstructor().newInstance();

        assertTrue(named.is(full));
        assertFalse(named.is(bare));
        assertTrue(named.is(full));
        assertTrue("by name, in another loader than the check's", named.is(new Impl()));
    }
}
