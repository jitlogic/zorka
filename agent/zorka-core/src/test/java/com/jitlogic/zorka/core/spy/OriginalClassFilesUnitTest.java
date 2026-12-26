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
package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Which class files are kept, and for how long. */
public class OriginalClassFilesUnitTest {

    private static final String NAME = "app.sub.Type";
    private static final String ANNOTATION = "Lapp/ann/Note;";

    /** Where the generated class has its annotation. */
    private enum Place { NONE, CLASS, METHOD, PARAMETER }

    /** What a class loader answers when it is asked for a resource. */
    private interface Resources {
        InputStream open(String name) throws IOException;
    }

    private static final class Loader extends ClassLoader {
        private final Resources resources;

        Loader(Resources resources) {
            this.resources = resources;
        }

        Class<?> define(byte[] classFile) {
            return defineClass(NAME, classFile, 0, classFile.length);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            try {
                return resources.open(name);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** A stream that notes whether it was closed. */
    private static class Stream extends ByteArrayInputStream {
        boolean closed;

        Stream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public void close() throws IOException {
            closed = true;
        }
    }

    private final OriginalClassFiles files = new OriginalClassFiles();

    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;
    private int oldLevel;

    private static ZorkaTrapperLogger logger() {
        return (ZorkaTrapperLogger) LoggerFactory.getLogger(OriginalClassFiles.class);
    }

    @Before
    public void swapTrapper() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // takes over what the replaced one held
        oldLevel = logger().getLogLevel();
        logger().setLogLevel(LocationAwareLogger.DEBUG_INT);
    }

    @After
    public void restoreTrapper() {
        logger().setLogLevel(oldLevel);
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private List<String> logged() {
        List<String> ret = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if ("OriginalClassFiles".equals(m.getTag())) {
                ret.add(m.getLogLevel() + " " + m.getMsg());
            }
        }
        return ret;
    }

    private static byte[] classFile(Place place, boolean visible) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, NAME.replace('.', '/'), null, "java/lang/Object", null);
        if (place == Place.CLASS) {
            cw.visitAnnotation(ANNOTATION, visible).visitEnd();
        }
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "(I)V", null, null);
        if (place == Place.METHOD) {
            mv.visitAnnotation(ANNOTATION, visible).visitEnd();
        }
        if (place == Place.PARAMETER) {
            mv.visitParameterAnnotation(0, ANNOTATION, visible).visitEnd();
        }
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Loads a class with an annotation the JVM drops, from a class loader that answers like this. */
    private static Class<?> loaded(Resources resources) {
        return new Loader(resources).define(classFile(Place.METHOD, false));
    }

    private int size() throws Exception {
        return CoreTestUtil.<Map<?, ?>>getField(files, "files").size();
    }

    @Test
    public void aFileWithAnAnnotationTheJvmDropsIsKept() {
        for (Place place : new Place[] {Place.CLASS, Place.METHOD, Place.PARAMETER}) {
            byte[] classFile = classFile(place, false);
            Stream stream = new Stream(classFile);
            List<String> asked = new ArrayList<String>();
            Class<?> type = new Loader(name -> {
                asked.add(name);
                return stream;
            }).define(classFile);

            files.remember(type);

            assertArrayEquals(place.name(), classFile, files.get(type));
            assertEquals(Collections.singletonList("app/sub/Type.class"), asked);
            assertTrue("closed", stream.closed);
        }
        assertEquals(Collections.emptyList(), logged());
    }

    @Test
    public void aFileThatTheJvmKeepsWholeIsNotRemembered() throws Exception {
        for (byte[] classFile : new byte[][] {classFile(Place.NONE, false), classFile(Place.CLASS, true),
                classFile(Place.METHOD, true), classFile(Place.PARAMETER, true)}) {
            Stream stream = new Stream(classFile);
            Class<?> type = new Loader(name -> stream).define(classFile);

            files.remember(type);

            assertNull(files.get(type));
            assertTrue("closed", stream.closed);
        }
        assertEquals(0, size());
        assertEquals(Collections.emptyList(), logged());
    }

    private void assertNotRemembered(Class<?> type, String reason) throws Exception {
        files.remember(type);

        assertNull(files.get(type));
        assertEquals(0, size());
        assertEquals(Collections.singletonList("DEBUG No class file of " + type.getName() + ": " + reason), logged());
        trapper.drain();
    }

    @Test
    public void aClassLoaderWithoutTheFileIsNamedAtDebug() throws Exception {
        assertNotRemembered(loaded(name -> null), "not found by its class loader");
        assertNotRemembered(Integer.class, "not found by its class loader"); // it has none
    }

    @Test
    public void aFailingClassLoaderIsNamedAtDebug() throws Exception {
        byte[] classFile = classFile(Place.METHOD, false);
        assertNotRemembered(loaded(name -> {
            throw new IllegalArgumentException("closed");
        }), "java.lang.IllegalArgumentException: closed");
        assertNotRemembered(loaded(name -> {
            throw new NoClassDefFoundError("app/Gone");
        }), "java.lang.NoClassDefFoundError: app/Gone");
        assertNotRemembered(loaded(name -> new Stream(classFile) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                throw new StackOverflowError("read");
            }
        }), "java.lang.StackOverflowError: read");
        assertNotRemembered(loaded(name -> new Stream(classFile) {
            @Override
            public void close() throws IOException {
                throw new IOException("close");
            }
        }), "java.io.IOException: close");
    }

    /** In a method of its own, so that no local variable keeps the loader. */
    private WeakReference<ClassLoader> rememberAndDrop() throws Exception {
        byte[] classFile = classFile(Place.METHOD, false);
        Class<?> type = loaded(name -> new ByteArrayInputStream(classFile));
        files.remember(type);
        assertEquals(1, size());
        return new WeakReference<ClassLoader>(type.getClassLoader());
    }

    @Test
    public void theClassLoaderOfARememberedClassIsCollected() throws Exception {
        WeakReference<ClassLoader> dropped = rememberAndDrop();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while ((dropped.get() != null || size() > 0) && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(20);
        }

        assertNull("loader is collected", dropped.get());
        assertEquals("the class file is gone too", 0, size());
    }
}
