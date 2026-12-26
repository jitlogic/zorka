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
package com.jitlogic.zorka.embedded;

import com.example.embedded.AnnotatedApp;
import com.example.embedded.LoadedClassesApp;
import com.example.other.Library;
import com.jitlogic.zorka.annotations.Counter;
import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/**
 * Classes loaded before the start, in a real JVM. {@code #budget} prints the times of the pass; they are not judged.
 */
public class EmbeddedLoadedClassesIT {

    private static final String LOGBACK = "ch.qos.logback.classic.Logger";
    private static final String CONNECTION = "sun.net.www.protocol.http.HttpURLConnection";
    private static final String MAIN = LoadedClassesApp.class.getName();
    private static final String BROKEN = "com.example.generated.Broken";

    private static final String STARTER = "ZORKA-starter";
    private static final String BACKGROUND = "ZORKA-retransform";

    private static final Pattern PASS = Pattern.compile(".* DEBUG LoadedClasses (pass: replay=\\d+ select=\\d+ "
            + "retransform=\\d+ probes=\\d+ own=(\\d+) blocks=(\\d+) left=(\\d+) refused=(\\d+))");

    /** A retransformation that the application noted. */
    private static final class Note {
        final String thread, type;

        Note(String note) {
            this.thread = note.substring(0, note.indexOf(' '));
            this.type = note.substring(note.indexOf(' ') + 1);
        }

        @Override
        public String toString() {
            return thread + " " + type;
        }
    }

    /** An application with its Logback and this many generated classes. */
    private static EmbeddedFork fork(String name, int count, int sleepMs) throws IOException {
        EmbeddedFork fork = new EmbeddedFork("loaded-classes-" + name, LoadedClassesApp.class)
                .appJar(System.getProperty("logback.classic.jar")).appJar(System.getProperty("logback.core.jar"))
                .appJar(System.getProperty("slf4j.api.jar"))
                .property("zorka.log.com.jitlogic.zorka.embedded.LoadedClasses", "DEBUG")
                .appArgs(String.valueOf(count), String.valueOf(sleepMs));
        for (int i = 0; i < count; i++) {
            fork.appClass(LoadedClassesApp.GENERATED + i, classFile(LoadedClassesApp.GENERATED + i, true, false));
        }
        return fork;
    }

    /**
     * @param valid   false: the method has no return, which the JVM finds out when it verifies the class
     * @param counted true: the method has the annotation {@code @Counter}
     */
    private static byte[] classFile(String name, boolean valid, boolean counted) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name.replace('.', '/'), null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "()V", null, null);
        if (counted) {
            AnnotationVisitor av = mv.visitAnnotation(Type.getDescriptor(Counter.class), false);
            av.visit("value", LoadedClassesApp.METRIC);
            av.visitEnd();
        }
        mv.visitCode();
        mv.visitInsn(valid ? Opcodes.RETURN : Opcodes.NOP);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<Note> notes(EmbeddedFork.Run run, String name) {
        return Arrays.stream(run.value(name).split(",")).filter(s -> !s.isEmpty()).map(Note::new)
                .collect(Collectors.toList());
    }

    private static List<String> types(List<Note> notes) {
        return notes.stream().map(n -> n.type).collect(Collectors.toList());
    }

    private static List<Note> on(String thread, List<Note> notes) {
        return notes.stream().filter(n -> n.thread.startsWith(thread)).collect(Collectors.toList());
    }

    /** @return the classes that must be retransformed, whatever else is */
    private static List<String> expected(int count) {
        List<String> names = new ArrayList<String>(Arrays.asList(LOGBACK, CONNECTION, MAIN));
        for (int i = 0; i < count; i++) {
            names.add(LoadedClassesApp.GENERATED + i);
        }
        return names;
    }

    private static void assertGroups(EmbeddedFork.Run run, List<String> types) {
        int main = types.indexOf(MAIN);
        int firstGenerated = 0;
        while (!types.get(firstGenerated).startsWith(LoadedClassesApp.GENERATED)) {
            firstGenerated++;
        }
        assertTrue("no " + LOGBACK + " first\n" + run.diag,
                types.contains(LOGBACK) && types.indexOf(LOGBACK) < main);
        assertTrue("no " + CONNECTION + " first\n" + run.diag,
                types.contains(CONNECTION) && types.indexOf(CONNECTION) < main);
        assertTrue("the main class is not before the others\n" + run.diag, main < firstGenerated);
    }

    /** The calls after the start are seen, so the replay has created the Modules: the settings name none. */
    private static void assertStartedWithProbes(EmbeddedFork.Run run) {
        run.assertValue("reason", "null");
        run.assertValue("log events", "1");
        run.assertValue("http requests", "1");
    }

    private static Matcher pass(EmbeddedFork.Run run) {
        List<Matcher> found = run.zorkaLines().stream().map(PASS::matcher).filter(Matcher::matches)
                .collect(Collectors.toList());
        assertEquals("lines about the pass\n" + run.diag, 1, found.size());
        return found.get(0);
    }

    @Test
    public void budget() throws Exception {
        EmbeddedFork.Run run = fork("budget", 200, 0).run();

        assertStartedWithProbes(run);
        List<Note> notes = notes(run, "retransformed at return");
        assertEquals("not on the thread of the start\n" + run.diag, notes.size(), on(STARTER, notes).size());
        List<String> types = types(notes);
        assertEquals("missing\n" + run.diag, new ArrayList<String>(), missing(200, types));
        assertEquals("twice\n" + run.diag, new HashSet<String>(types).size(), types.size());
        assertGroups(run, types);

        Matcher pass = pass(run);
        System.out.println(System.getProperty("java.version") + ", 200 generated classes: " + pass.group(1));
        assertEquals(run.diag, "1", pass.group(3));
        assertEquals(run.diag, "0", pass.group(4));
        assertEquals(run.diag, "0", pass.group(5));
    }

    /** One block takes more than 500 ms on any host. */
    @Test
    public void cutOff() throws Exception {
        EmbeddedFork fork = fork("cut-off", 600, 3);
        for (int i = 0; i < 600; i++) {
            fork.appClass(LoadedClassesApp.GENERATED + i, classFile(LoadedClassesApp.GENERATED + i, true, true));
        }

        EmbeddedFork.Run run = fork.run();

        assertStartedWithProbes(run);
        List<Note> notes = notes(run, "retransformed");
        List<Note> starter = on(STARTER, notes);
        assertEquals("changed after the return\n" + run.diag,
                starter.size(), on(STARTER, notes(run, "retransformed at return")).size());
        assertTrue(starter.size() + " classes on the thread of the start\n" + run.diag,
                starter.size() > 0 && starter.size() % 250 == 0 && starter.size() < notes.size());
        assertEquals("on another thread\n" + run.diag, notes.size(), starter.size() + on(BACKGROUND, notes).size());
        assertGroups(run, types(starter));

        List<String> types = types(notes);
        assertEquals("missing\n" + run.diag, new ArrayList<String>(), missing(600, types));
        assertEquals("twice\n" + run.diag, new HashSet<String>(types).size(), types.size());
        assertEquals(run.diag, notes.size() - starter.size(), Integer.parseInt(pass(run).group(4)));
        run.assertValue("counted", "600"); // one call of each class, those of the background too
    }

    /** Counters have the calls after the start: 2, then 3 after the second and 4 after the third retransformation. */
    @Test
    public void annotations() throws Exception {
        EmbeddedFork fork = new EmbeddedFork("loaded-classes-annotations", AnnotatedApp.class)
                .property("zorka.log.com.jitlogic.zorka.core.spy.SpyClassTransformer", "INFO");
        String library = Library.class.getName().replace('.', '/') + ".class";
        Path lib = fork.dir().resolve("lib");
        Files.createDirectories(lib.resolve(library).getParent());
        try (InputStream in = Library.class.getClassLoader().getResourceAsStream(library)) {
            Files.copy(in, lib.resolve(library));
        }

        EmbeddedFork.Run run = fork.appJar(lib.toString()).run();

        run.assertValue("reason", "null");
        run.assertValue("retransformed after the start", "1,1,null");
        run.assertValue("counted after the start", "2,2,null");
        run.assertValue("retransformed after the second", "2,2,null");
        run.assertValue("counted after the second", "5,5,null");
        run.assertValue("asked the agent", "true");
        run.assertValue("retransformed after the third", "3,3,null");
        run.assertValue("counted after the third", "9,9,null");
        for (String type : new String[] {AnnotatedApp.class.getName(), AnnotatedApp.class.getName() + "$Own"}) {
            assertEquals("contexts of " + type + "\n" + run.diag, 1, run.zorkaLines().stream()
                    .filter(l -> l.contains("NEW: SpyContext") && l.endsWith("code=" + type + ".call()")).count());
        }
        assertEquals(run.diag, 0, run.zorkaLines().stream().filter(l -> l.contains(" ERROR ")).count());
    }

    @Test
    public void refused() throws Exception {
        EmbeddedFork.Run run = fork("refused", 20, 0).appArgs(BROKEN).appClass(BROKEN, classFile(BROKEN, false, false)).run();

        assertStartedWithProbes(run);
        List<Note> notes = notes(run, "retransformed at return");
        assertEquals("not on the thread of the start\n" + run.diag, notes.size(), on(STARTER, notes).size());
        List<String> types = types(notes);
        assertEquals("missing\n" + run.diag, new ArrayList<String>(), missing(20, types));
        assertTrue("not tried\n" + run.diag, types.contains(BROKEN));
        assertEquals(run.diag, "1", pass(run).group(5));
        assertEquals("messages about the class\n" + run.diag, 1, run.zorkaLines().stream().filter(l -> l.contains(
                " DEBUG LoadedClasses Error when trying to retransform class:" + BROKEN)).count());
    }

    private static List<String> missing(int count, List<String> types) {
        List<String> missing = expected(count);
        missing.removeAll(new HashSet<String>(types));
        return missing;
    }
}
