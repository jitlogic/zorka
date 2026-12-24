package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.AnnotationData;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.Assert.*;

/** What a handler registered with {@code onAnnotations} gets of a class file. */
public class AnnotationReaderUnitTest extends AnnotationTestBase {

    @Before
    public void register() {
        spy.onAnnotations(PKG, m -> {
            seen.add(m);
            return Collections.emptyList();
        });
    }

    private void read(byte[] classFile) throws Exception {
        assertNull("nothing instrumented", transform(new Loader(), FIX, classFile));
    }

    private static String text(List<AnnotationData> annotations) {
        List<String> lst = new ArrayList<String>();
        for (AnnotationData a : annotations) {
            lst.add(a.type().substring(PKG.length() + 1) + a.values());
        }
        return lst.toString();
    }

    private static List<String> names(AnnotatedMethod m) {
        List<String> lst = new ArrayList<String>();
        for (int i = 0; i < Type.getArgumentTypes(m.descriptor()).length; i++) {
            lst.add(m.parameterName(i));
        }
        return lst;
    }

    @Test
    public void annotationsOfBothRetentionsWithTheirValues() throws Exception {
        read(classFile(FIX));
        AnnotatedMethod full = method("full");

        assertEquals(FIX, full.className());
        assertEquals("()V", full.descriptor());
        assertEquals(Opcodes.ACC_PUBLIC, full.access() & Opcodes.ACC_PUBLIC);
        assertEquals("[Mark{value=class}]", text(full.classAnnotations()));

        AnnotationData mark = null, all = null;
        for (AnnotationData a : full.annotations()) {
            if (a.type().equals(PKG + ".Mark")) mark = a;
            if (a.type().equals(PKG + ".Full")) all = a;
        }
        assertEquals("other packages are left out", 2, full.annotations().size());
        assertTrue("defaults are not in the class file", mark.values().isEmpty());

        Map<String, Object> v = all.values();
        assertEquals(7, v.get("number"));
        assertEquals(8L, v.get("big"));
        assertEquals(1.5, v.get("real"));
        assertEquals(true, v.get("flag"));
        assertEquals('x', v.get("letter"));
        assertEquals("abc", v.get("text"));
        assertEquals("java.lang.String", v.get("type"));
        assertEquals("HIGH", v.get("level"));
        assertEquals("p", ((AnnotationData) v.get("part")).values().get("value"));
        assertEquals(PKG + ".Part", ((AnnotationData) v.get("part")).type());
        assertEquals(Arrays.asList(1, 2), v.get("numbers"));
        assertEquals(Arrays.asList("a", "b"), v.get("texts"));
        assertEquals(Arrays.asList("int", PKG + ".Level"), v.get("types"));
        assertEquals(Arrays.asList("HIGH", "LOW"), v.get("levels"));
        List<?> parts = (List<?>) v.get("parts");
        assertEquals(2, parts.size());
        assertEquals("p2", ((AnnotationData) parts.get(1)).values().get("value"));
    }

    @Test
    public void emptyArraysAreEmptyLists() throws Exception {
        read(classFile(FIX));

        Map<String, Object> v = method("emptyArrays").annotations().get(0).values();
        assertEquals(Collections.emptyList(), v.get("numbers"));
        assertEquals(Collections.emptyList(), v.get("texts"));
    }

    @Test
    public void constructorsBridgesLambdasAndAbstractMethodsAreNotPassed() throws Exception {
        read(classFile(FIX));

        List<String> methods = new ArrayList<String>();
        for (AnnotatedMethod m : seen) {
            methods.add(m.methodName() + m.descriptor());
        }
        Collections.sort(methods);
        assertEquals(Arrays.asList(
                "apply(Ljava/lang/String;)Ljava/lang/String;",
                "emptyArrays()V",
                "failing()V",
                "full()V",
                "overloaded(I)Ljava/lang/String;",
                "overloaded(Ljava/lang/String;)Ljava/lang/String;",
                "params(JDLjava/lang/String;)Ljava/lang/String;",
                "staticParams(DJLjava/lang/String;)Ljava/lang/String;"), methods);
    }

    @Test
    public void parameterAnnotationsByPosition() throws Exception {
        read(classFile(FIX));

        AnnotatedMethod m = method("params");
        assertEquals("[]", text(m.parameterAnnotations(0)));
        assertEquals("[Mark{value=d}]", text(m.parameterAnnotations(1)));
        assertEquals(new TreeSet<String>(Arrays.asList("Mark{value=n2}", "Part{value=n}")),
                new TreeSet<String>(Arrays.asList(text(Collections.singletonList(m.parameterAnnotations(2).get(0)))
                        .replaceAll("[\\[\\]]", ""), text(Collections.singletonList(m.parameterAnnotations(2).get(1)))
                        .replaceAll("[\\[\\]]", ""))));

        AnnotatedMethod s = method("staticParams");
        assertEquals("[Mark{value=s}]", text(s.parameterAnnotations(1)));
        assertEquals("[Part{value=t}]", text(s.parameterAnnotations(2)));
    }

    @Test
    public void namesFromTheLocalVariableTable() throws Exception {
        read(classFile(FIX));

        assertEquals(Arrays.asList("id", "amount", "name"), names(method("params")));
        assertEquals(Arrays.asList("amount", "id", "text"), names(method("staticParams")));
    }

    /** The fixture without debug information; with names, each parameter gets a {@code MethodParameters} entry. */
    private static byte[] stripped(boolean names) throws Exception {
        ClassWriter cw = new ClassWriter(0);
        new ClassReader(classFile(FIX)).accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                for (int i = 0; names && i < Type.getArgumentTypes(desc).length; i++) {
                    mv.visitParameter("declared" + i, 0);
                }
                return mv;
            }
        }, ClassReader.SKIP_DEBUG);
        return cw.toByteArray();
    }

    @Test
    public void namesFromMethodParameters() throws Exception {
        read(stripped(true));

        assertEquals(Arrays.asList("declared0", "declared1", "declared2"), names(method("params")));
        assertEquals(Arrays.asList("declared0", "declared1", "declared2"), names(method("staticParams")));
    }

    @Test
    public void namesAreNullWithoutBoth() throws Exception {
        read(stripped(false));

        assertEquals(Arrays.asList(null, null, null), names(method("params")));
        assertEquals("annotations are read all the same", "[Mark{value=d}]",
                text(method("params").parameterAnnotations(1)));
    }

    @Test
    public void variableThatTakesOverTheSlotOfAParameterIsNotItsName() throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, FIX.replace('.', '/'), null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "reused", "(I)V", null, null);
        mv.visitAnnotation("L" + PKG.replace('.', '/') + "/Mark;", true).visitEnd();
        mv.visitCode();
        Label start = new Label(), later = new Label(), end = new Label();
        mv.visitLabel(start);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ISTORE, 0);
        mv.visitLabel(later);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(end);
        mv.visitLocalVariable("variable", "I", null, later, end, 0);
        mv.visitLocalVariable("parameter", "I", null, start, later, 0);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();

        read(cw.toByteArray());

        assertEquals("parameter", method("reused").parameterName(0));
    }

    @Test
    public void syntheticLeadingParametersAreCounted() throws Exception {
        String desc = "L" + PKG.replace('.', '/') + "/Mark;";
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, FIX.replace('.', '/'), null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "generated", "(IJLjava/lang/String;)V", null, null);
        mv.visitAnnotableParameterCount(2, true); // the table leaves out the first parameter; the other one is full
        AnnotationVisitor av = mv.visitParameterAnnotation(1, desc, true);
        av.visit("value", "visible");
        av.visitEnd();
        mv.visitAnnotableParameterCount(3, false);
        av = mv.visitParameterAnnotation(1, desc, false);
        av.visit("value", "invisible");
        av.visitEnd();
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 5);
        mv.visitEnd();
        cw.visitEnd();

        read(cw.toByteArray());

        AnnotatedMethod m = method("generated");
        assertEquals("[]", text(m.parameterAnnotations(0)));
        assertEquals("[Mark{value=invisible}]", text(m.parameterAnnotations(1)));
        assertEquals("[Mark{value=visible}]", text(m.parameterAnnotations(2)));
    }

    @Test
    public void resultsCannotBeChanged() throws Exception {
        read(classFile(FIX));

        AnnotatedMethod m = method("full");
        for (List<?> lst : Arrays.<List<?>>asList(m.annotations(), m.classAnnotations(),
                method("params").parameterAnnotations(1),
                (List<?>) method("emptyArrays").annotations().get(0).values().get("numbers"))) {
            try {
                lst.add(null);
                fail("changed " + lst);
            } catch (UnsupportedOperationException expected) {
                // read-only
            }
        }
        try {
            m.classAnnotations().get(0).values().clear();
            fail("changed");
        } catch (UnsupportedOperationException expected) {
            // read-only
        }
    }
}
