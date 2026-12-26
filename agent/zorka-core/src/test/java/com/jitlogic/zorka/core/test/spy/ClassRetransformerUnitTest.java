/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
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

import com.jitlogic.zorka.core.spy.ClassRetransformer;
import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import org.junit.After;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.slf4j.event.Level;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;
import static org.slf4j.spi.LocationAwareLogger.DEBUG_INT;
import static org.slf4j.spi.LocationAwareLogger.TRACE_INT;

public class ClassRetransformerUnitTest {

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private final MemoryTrapper trapper = new MemoryTrapper();
    private final ZorkaTrapperLogger log = new ZorkaTrapperLogger("test.User", DEBUG_INT, trapper);
    private final ClassRetransformer retransformer = new ClassRetransformer(jvm.instrumentation, log);

    @After
    public void clearInterrupt() {
        Thread.interrupted();
    }

    private static class Loader extends ClassLoader {
        Class<?> define(String name, int access) {
            ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V1_8, access, name.replace('.', '/'), null, "java/lang/Object", null);
            cw.visitEnd();
            byte[] b = cw.toByteArray();
            return defineClass(name, b, 0, b.length);
        }
    }

    /** @return empty classes gen.C0, gen.C1, … */
    private static List<Class<?>> classes(int count) {
        Loader loader = new Loader();
        List<Class<?>> ret = new ArrayList<Class<?>>();
        for (int i = 0; i < count; i++) {
            ret.add(loader.define("gen.C" + i, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER));
        }
        return ret;
    }

    private static List<String> names(List<Class<?>> classes) {
        List<String> ret = new ArrayList<String>();
        for (Class<?> c : classes) {
            ret.add(c.getName());
        }
        return ret;
    }

    /** @return level, tag and text of what was logged */
    private List<String> logged() {
        List<String> ret = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            ret.add(m.getLogLevel() + " " + m.getTag() + " " + m.getMsg());
        }
        return ret;
    }

    @Test
    public void aListIsRetransformedInBlocksInItsOrder() {
        List<Class<?>> classes = classes(600);

        assertEquals(0, retransformer.retransform(classes, 250, 0, Level.DEBUG));

        assertEquals(Arrays.asList(classes.subList(0, 250), classes.subList(250, 500), classes.subList(500, 600)),
            jvm.retransformCalls);
        assertEquals(Collections.<String>emptyList(), logged());
    }

    @Test
    public void aClassTheJvmRefusesIsLeftOutAndTheRestOfItsBlockIsRetransformedOnce() {
        List<Class<?>> classes = classes(250);
        jvm.refused.add(classes.get(77));

        assertEquals(1, retransformer.retransform(classes, 250, 0, Level.DEBUG));

        List<Class<?>> rest = new ArrayList<Class<?>>(classes);
        rest.remove(77);
        assertEquals(names(rest), new ArrayList<String>(jvm.retransformed));
        assertEquals(Collections.singletonList("DEBUG User Error when trying to retransform class:gen.C77"), logged());
        assertEquals("refused: gen.C77", trapper.getAll().get(0).getE().getMessage());
    }

    @Test
    public void blocksOfOneGiveOneCallPerClassAndOneErrorPerRefusedClass() {
        List<Class<?>> classes = classes(4);
        jvm.refused.add(classes.get(0));
        jvm.refused.add(classes.get(2));

        assertEquals(2, retransformer.retransform(classes, 1, 0, Level.ERROR));

        assertEquals(Arrays.asList(classes.subList(0, 1), classes.subList(1, 2), classes.subList(2, 3),
            classes.subList(3, 4)), jvm.retransformCalls);
        assertEquals(Arrays.asList("ERROR User Error when trying to retransform class:gen.C0",
            "ERROR User Error when trying to retransform class:gen.C2"), logged());
    }

    @Test
    public void anInterruptedWaitRetransformsNoClassAgain() {
        List<Class<?>> classes = classes(4);
        Thread.currentThread().interrupt();

        assertEquals(0, retransformer.retransform(classes, 2, 100, Level.ERROR));

        assertEquals(Arrays.asList(classes.subList(0, 2), classes.subList(2, 4)), jvm.retransformCalls);
        assertEquals(Collections.singletonList("ERROR User Error when trying to retransform class:gen.C1"), logged());
        assertTrue(trapper.getAll().get(0).getE() instanceof InterruptedException);
    }

    @Test
    public void withoutAWaitAnInterruptStaysWithTheThread() {
        Thread.currentThread().interrupt();

        assertEquals(0, retransformer.retransform(classes(4), 2, 0, Level.ERROR));

        assertTrue(Thread.currentThread().isInterrupted());
        assertEquals(Collections.<String>emptyList(), logged());
    }

    @Test
    public void eachClassIsTracedOnceAlsoWhenItsBlockIsHalved() {
        log.setLogLevel(TRACE_INT);
        List<Class<?>> classes = classes(2);
        jvm.refused.add(classes.get(1));

        retransformer.retransform(classes, 2, 0, Level.DEBUG);

        assertEquals(Arrays.asList("TRACE User Retransforming class: gen.C0", "TRACE User Retransforming class: gen.C1",
            "DEBUG User Error when trying to retransform class:gen.C1"), logged());
    }

    @Test
    public void onlyClassesTheJvmCanChangeAreSelected() {
        Loader loader = new Loader();
        Class<?> changeable = loader.define("sel.A", Opcodes.ACC_PUBLIC);
        Class<?> itf = loader.define("sel.I", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        Class<?> fixed = loader.define("sel.F", Opcodes.ACC_PUBLIC);
        Class<?> other = loader.define("other.B", Opcodes.ACC_PUBLIC);
        jvm.loaded.addAll(Arrays.asList(changeable, itf, fixed, other));
        jvm.unmodifiable.add(fixed);

        assertEquals(Collections.<Class<?>>singletonList(changeable), retransformer.select(null, matching("sel.*"), true, false));

        assertEquals("asked only for classes that match", Arrays.asList(changeable, fixed), jvm.askedModifiable);
        assertTrue(retransformer.canRetransform(changeable));
        assertFalse(retransformer.canRetransform(itf));
        assertFalse(retransformer.canRetransform(fixed));
    }

    @Test
    public void aDefinitionSelectsClassesOfEitherSetAndTheTracerThoseThatDiffer() {
        List<Class<?>> classes = classes(3);
        jvm.loaded.addAll(classes);
        SpyMatcherSet before = matching("gen.C0", "gen.C1");
        SpyMatcherSet after = matching("gen.C1", "gen.C2");

        assertEquals(classes, retransformer.select(before, after, true, false));
        assertEquals(Arrays.asList(classes.get(0), classes.get(2)), retransformer.select(before, after, false, false));
    }

    private static SpyMatcherSet matching(String... classNames) {
        SpyMatcher[] matchers = new SpyMatcher[classNames.length];
        for (int i = 0; i < matchers.length; i++) {
            matchers[i] = SpyMatcher.fromString(classNames[i]);
        }
        return new PatternMatcherSet(matchers);
    }
}
