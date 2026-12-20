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

import com.jitlogic.zorka.core.spy.SpyClassVisitor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.test.spy.support.TestSpyTransformer;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.instrument.IllegalClassFormatException;
import java.lang.reflect.Field;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The per-thread recursion guard of the transformer: a class name is held in it only while that class is being
 * transformed, however the transform ends.
 */
public class TransformFailureUnitTest extends BytecodeInstrumentationFixture {

    private static final String NAME = "tl/Target";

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

    private static ClassLoader newLoader() {
        return new ClassLoader(ClassLoader.getSystemClassLoader()) {
        };
    }

    /** Highest major among the Opcodes.V* constants of the ASM on the classpath. */
    private static int newestAsmMajor() throws Exception {
        int max = 0;
        for (Field f : Opcodes.class.getFields()) {
            if (f.getName().matches("V\\d+") && f.getType() == int.class) {
                max = Math.max(max, f.getInt(null) & 0xffff);
            }
        }
        return max;
    }

    private SpyDefinition probe() {
        return spy.instance("x").onEnter(spy.fetchTime("E0")).include(spy.byMethod("tl.Target", "run"));
    }

    @Test
    public void testValidClassTransformedAfterFailedTransformOfSameName() throws Exception {
        engine.add(probe());
        byte[] valid = generateTarget();
        byte[] tooNew = generateTarget();
        int newest = newestAsmMajor() + 1;
        tooNew[6] = (byte) (newest >> 8);
        tooNew[7] = (byte) newest;

        assertNull("class newer than ASM reads makes the transform fail",
                engine.transform(newLoader(), NAME, null, null, tooNew));

        assertNotNull("the failed transform must not block later transforms of the same class name",
                engine.transform(newLoader(), NAME, null, null, valid));
    }

    @Test
    public void testRecursiveTransformOfSameClassReturnsNullAndKeepsOuterEntry() throws Exception {
        final byte[] valid = generateTarget();
        final byte[][] nested = new byte[2][];
        final int[] calls = {0};

        engine = new TestSpyTransformer(
                agentInstance.getSymbolRegistry(),
                agentInstance.getTracer(),
                agentInstance.getConfig(),
                agentInstance.getRetransformer()) {
            @Override
            protected SpyClassVisitor createVisitor(ClassLoader classLoader, String className,
                                                    List<SpyDefinition> found, Tracer tracer, ClassWriter cw) {
                if (calls[0]++ == 0) {
                    try {
                        nested[0] = transform(newLoader(), NAME, null, null, valid);
                        nested[1] = transform(newLoader(), NAME, null, null, valid);
                    } catch (IllegalClassFormatException e) {
                        throw new RuntimeException(e);
                    }
                }
                return super.createVisitor(classLoader, className, found, tracer, cw);
            }
        };
        engine.add(probe());

        byte[] outer = engine.transform(newLoader(), NAME, null, null, valid);

        assertEquals("only the outer transform got as far as the visitor", 1, calls[0]);
        assertNull("recursive transform of the class being transformed is skipped", nested[0]);
        assertNull("the first recursive call did not clear the outer entry", nested[1]);
        assertNotNull("outer transform completes", outer);
        assertNotNull("a finished transform clears the entry", engine.transform(newLoader(), NAME, null, null, valid));
    }
}
