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

    /** The names of the tracing design § 10, for good. */
    @Test
    public void theNamesOfTheSpanOperationsAndStatesDoNotChange() {
        assertArrayEquals(new String[] {"begin", "enter", "leave", "capture", "inject", "end", "drop"}, new String[] {
                Bridge.SPAN_OP_BEGIN, Bridge.SPAN_OP_ENTER, Bridge.SPAN_OP_LEAVE, Bridge.SPAN_OP_CAPTURE,
                Bridge.SPAN_OP_INJECT, Bridge.SPAN_OP_END, Bridge.SPAN_OP_DROP});
        assertArrayEquals(new String[] {"state", "ACTIVE", "IDS_ONLY"},
                new String[] {Bridge.SPAN_STATE, Bridge.SPAN_ACTIVE, Bridge.SPAN_IDS_ONLY});
        assertArrayEquals(new String[] {"ids", "spanGroups"},
                new String[] {Bridge.SPAN_CONTROL_IDS, Bridge.SPAN_CONTROL_GROUPS});
    }

    @Test
    public void theLayoutOfTheSpanRowsDoesNotChange() {
        assertArrayEquals(new int[] {0, 1, 2, 3, 4}, new int[] {
                Bridge.SPAN_BEGIN_PARENT, Bridge.SPAN_BEGIN_CAPTURED, Bridge.SPAN_BEGIN_KIND, Bridge.SPAN_BEGIN_START,
                Bridge.SPAN_BEGIN_HEADER});
        assertArrayEquals(new int[] {0, 1, 2, 3}, new int[] {
                Bridge.SPAN_BEGUN_LINK, Bridge.SPAN_BEGUN_TRACE_ID, Bridge.SPAN_BEGUN_PARENT_ID,
                Bridge.SPAN_BEGUN_SPAN_ID});
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6}, new int[] {
                Bridge.SPAN_END_LINK, Bridge.SPAN_END_TIME, Bridge.SPAN_END_TYPE, Bridge.SPAN_END_ATTRIBUTES,
                Bridge.SPAN_END_ERROR_TYPE, Bridge.SPAN_END_ERROR, Bridge.SPAN_END_KEEP});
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
