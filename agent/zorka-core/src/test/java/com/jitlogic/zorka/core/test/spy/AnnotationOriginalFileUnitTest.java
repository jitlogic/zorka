/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.core.test.spy.support.InvisibleFixture;
import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Classes loaded before the Agent: the JVM offers them without the annotations, their files have them. */
public class AnnotationOriginalFileUnitTest extends AnnotationTestBase {

    private static final String NAME = InvisibleFixture.class.getName();

    /** Gives every method with an annotation a definition that notes the event. */
    private void register(String event) {
        spy.registerAnnotations(PKG, m -> {
            if (m.annotations().isEmpty()) {
                return Collections.emptyList();
            }
            events.add(event + " asked for " + m.methodName());
            return Collections.singletonList(spy.instance(event).onEnter(event(event)));
        });
    }

    /** Defines the fixture as it is in its file, as if it was loaded before the Agent. */
    private static Class<?> loaded(Loader loader) throws Exception {
        return loader.define(NAME, classFile(NAME));
    }

    /**
     * What the JVM offers for a class that it loaded with this file: the invisible annotations are gone, the constant
     * pool is still that of the file.
     */
    private static byte[] offered(byte[] classFile) {
        ClassReader reader = new ClassReader(classFile);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
                    @Override
                    public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                        return visible ? super.visitAnnotation(desc, true) : null;
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }

    /** The fixture with other texts in its code. */
    private static byte[] withOtherCode(byte[] classFile) {
        ClassReader reader = new ClassReader(classFile);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
                    @Override
                    public void visitLdcInsn(Object value) {
                        super.visitLdcInsn("other " + value);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }

    /** @return an object of the woven class */
    private static Object create(byte[] woven) throws Exception {
        assertNotNull("not woven", woven);
        return new Loader().define(NAME, woven).getConstructor().newInstance();
    }

    private List<Integer> ids() throws Exception {
        List<Integer> ids = new ArrayList<Integer>(ctxById().keySet());
        Collections.sort(ids);
        return ids;
    }

    /** @return the events since the last call */
    private List<String> events() {
        List<String> ret = new ArrayList<String>(events);
        events.clear();
        return ret;
    }

    @Test
    public void withoutTheFileTheAnnotationsHaveNoEffect() throws Exception {
        register("a");
        byte[] offered = offered(classFile(NAME));
        assertTrue("the constant pool still names the annotation",
                new String(offered, StandardCharsets.ISO_8859_1).contains("L" + PKG.replace('.', '/') + "/Part;"));

        assertNull(retransform(loaded(new Loader()), offered));

        assertEquals(Collections.emptyList(), events());
        assertEquals(Collections.emptyList(), ids());
    }

    @Test
    public void aRememberedClassKeepsItsProbesAtEachRetransformation() throws Exception {
        register("a");
        Class<?> type = loaded(new Loader());
        byte[] offered = offered(classFile(NAME));
        spyTransformer.getOriginalClassFiles().remember(type);

        byte[] first = retransform(type, offered);
        List<Integer> ids = ids();
        byte[] second = retransform(type, offered);

        assertEquals("one call of the handler per method", Arrays.asList("a asked for one", "a asked for two"), events());
        assertEquals("one per annotated method", 2, ids.size());
        assertEquals(ids, ids());
        assertArrayEquals(first, second);
        Object obj = create(second);
        assertEquals("one", invoke(obj, "one"));
        assertEquals("plain", invoke(obj, "plain"));
        assertEquals("two", invoke(obj, "two"));
        assertEquals(Arrays.asList("a", "a"), events());
    }

    @Test
    public void aHandlerRegisteredLaterFindsTheAnnotationsToo() throws Exception {
        register("a");
        Class<?> type = loaded(new Loader());
        byte[] offered = offered(classFile(NAME));
        spyTransformer.getOriginalClassFiles().remember(type);
        retransform(type, offered);
        events();

        register("b");
        byte[] second = retransform(type, offered);

        assertEquals(Arrays.asList("b asked for one", "b asked for two"), events());
        invoke(create(second), "one");
        assertEquals(Arrays.asList("a", "b"), events());
    }

    /** Another class of that name, for example in a second class loader. */
    @Test
    public void aClassThatIsBeingLoadedIsReadFromItsOwnBytes() throws Exception {
        register("a");
        Loader loader = new Loader();
        spyTransformer.getOriginalClassFiles().remember(loaded(loader));

        assertNull(transform(loader, NAME, offered(classFile(NAME))));
        assertNotNull(transform(new Loader(), NAME, classFile(NAME)));
    }

    /** After a rebuild the file may be newer than the class. */
    @Test
    public void theWovenClassComesFromTheJvmAndNotFromTheFile() throws Exception {
        register("a");
        byte[] file = withOtherCode(classFile(NAME));
        Class<?> type = loaded(new Loader() {
            @Override
            public InputStream getResourceAsStream(String name) {
                return new ByteArrayInputStream(file);
            }
        });
        spyTransformer.getOriginalClassFiles().remember(type);

        Object obj = create(retransform(type, offered(classFile(NAME))));

        events();
        assertEquals("one", invoke(obj, "one"));
        assertEquals(Collections.singletonList("a"), events());
    }
}
