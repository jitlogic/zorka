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

import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.SpyClassVisitor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.test.spy.support.TestSpyTransformer;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.instrument.IllegalClassFormatException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * Spy definitions are registered (by Modules created during class loads) while other threads transform classes.
 */
public class ConcurrentRegistrationUnitTest extends BytecodeInstrumentationFixture {

    private static final String NAME = "tl/Target";

    /** Only keeps a broken test from hanging: no outcome depends on it. */
    private static final long LIMIT_SECONDS = 60;

    /** Spy definitions passed to the visitor, one list per transformed class. */
    private final List<List<SpyDefinition>> found = new ArrayList<List<SpyDefinition>>();

    /**
     * A definition that matches nothing and, once armed, holds the first transform that asks for its matchers.
     */
    private static class Gate extends SpyDefinition {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);
        volatile boolean armed;

        Gate() {
            super("gate");
        }

        @Override
        public PatternMatcherSet getMatcherSet() {
            if (armed) {
                armed = false;
                entered.countDown();
                await(resume);
            }
            return super.getMatcherSet();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("latch not opened in time", latch.await(LIMIT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    @Before
    public void setUpRecordingEngine() {
        engine = new TestSpyTransformer(
                agentInstance.getSymbolRegistry(),
                agentInstance.getTracer(),
                agentInstance.getConfig(),
                agentInstance.getRetransformer()) {
            @Override
            protected SpyClassVisitor createVisitor(ClassLoader classLoader, String className,
                                                    List<SpyDefinition> sdefs, Tracer tracer, ClassWriter cw) {
                found.add(new ArrayList<SpyDefinition>(sdefs));
                return super.createVisitor(classLoader, className, sdefs, tracer, cw);
            }
        };
    }

    private static byte[] generateTarget() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, NAME, null, "java/lang/Object", null);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor run = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        run.visitCode();
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();

        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        assertTrue("class must be long enough for the transformer to look at it", bytes.length >= 128);
        return bytes;
    }

    private byte[] transformTarget() throws IllegalClassFormatException {
        ClassLoader loader = new ClassLoader(ClassLoader.getSystemClassLoader()) {
        };
        return engine.transform(loader, NAME, null, null, generateTarget());
    }

    private SpyDefinition probe(String name) {
        return spy.instance(name).onEnter(spy.fetchTime("E0")).include(spy.byMethod("tl.Target", "run"));
    }

    private static List<String> names(List<SpyDefinition> sdefs) {
        List<String> ret = new ArrayList<String>();
        for (SpyDefinition sdef : sdefs) {
            ret.add(sdef.getName());
        }
        return ret;
    }

    @Test
    public void testTransformSurvivesRegistrationChangesOnAnotherThread() throws Exception {
        Gate gate = new Gate();
        engine.add(gate);
        engine.add(probe("a"));
        engine.add(probe("b"));
        SpyDefinition c = engine.add(probe("c"));
        gate.armed = true;

        final AtomicReference<byte[]> transformed = new AtomicReference<byte[]>();
        Thread loading = new Thread(() -> {
            try {
                transformed.set(transformTarget());
            } catch (IllegalClassFormatException e) {
                throw new AssertionError(e);
            }
        });
        loading.setDaemon(true);
        loading.start();

        try {
            await(gate.entered);
            engine.add(probe("d"));
            engine.remove(c);
        } finally {
            gate.resume.countDown();
            loading.join(TimeUnit.SECONDS.toMillis(LIMIT_SECONDS));
        }

        assertFalse("the transform finished", loading.isAlive());
        assertNotNull("the transform succeeded", transformed.get());
        assertEquals("definitions registered when the transform started",
                Arrays.asList("a", "b", "c"), names(found.get(0)));

        assertNotNull(transformTarget());
        assertEquals("later transforms see the changes",
                Arrays.asList("a", "b", "d"), names(found.get(1)));
    }

    @Test
    public void testReplacedDefinitionKeepsItsPlace() throws Exception {
        engine.add(probe("a"));
        engine.add(probe("b"));
        engine.add(probe("c"));
        SpyDefinition newB = probe("b");
        engine.add(newB);

        assertNotNull(transformTarget());

        assertEquals(Arrays.asList("a", "b", "c"), names(found.get(0)));
        assertSame(newB, found.get(0).get(1));
    }
}
