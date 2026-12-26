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

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The application's side compiles against {@link Bridge} and {@link EmbeddedAgent} and must not link to them: only a
 * constant with a value in the class file is copied by the compiler.
 */
public class BridgeConstantsUnitTest {

    @Test
    public void everyPublicStaticFieldIsACompileTimeConstant() throws Exception {
        for (Class<?> type : new Class<?>[] {Bridge.class, EmbeddedAgent.class}) {
            List<String> constants = new ArrayList<String>();
            List<String> others = new ArrayList<String>();
            read(type, constants, others);
            assertEquals(type.getName(), new ArrayList<String>(), others);
            assertTrue(type.getName(), constants.contains("PROTOCOL"));
        }
    }

    /** An Adapter keeps the numbers it was compiled with: they are those of the metrics design § 7 for good. */
    @Test
    public void theLayoutOfTheMetricRowsDoesNotChange() {
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8}, new int[] {
                Bridge.METRIC_OPERATION, Bridge.METRIC_ID, Bridge.METRIC_KIND, Bridge.METRIC_NAME, Bridge.METRIC_UNIT,
                Bridge.METRIC_LABEL_KEYS, Bridge.METRIC_LABEL_VALUES, Bridge.METRIC_COUNT, Bridge.METRIC_VALUE});
        assertArrayEquals(new int[] {0, 1}, new int[] {Bridge.METRIC_ADD, Bridge.METRIC_REMOVE});
        assertArrayEquals(new String[] {"call", "counter", "gauge"},
                new String[] {Bridge.METRIC_CALL, Bridge.METRIC_COUNTER, Bridge.METRIC_GAUGE});
    }

    private static void read(Class<?> type, List<String> constants, List<String> others) throws IOException {
        try (InputStream in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                    if ((access & Opcodes.ACC_PUBLIC) != 0 && (access & Opcodes.ACC_STATIC) != 0) {
                        boolean copied = descriptor.length() == 1 || descriptor.equals("Ljava/lang/String;");
                        (copied && value != null ? constants : others).add(name);
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE);
        }
    }
}
