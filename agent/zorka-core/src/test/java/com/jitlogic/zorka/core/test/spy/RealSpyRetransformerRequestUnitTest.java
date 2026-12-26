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

import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** How the requests of the Standalone Agent reach the JVM: one class per call, and what the log says about them. */
public class RealSpyRetransformerRequestUnitTest extends ZorkaFixture {

    private static final Class<?> A = ArrayList.class;
    private static final Class<?> B = HashSet.class;
    private static final Class<?> C = Collections.class;

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;

    @Before
    public void swapTrapper() {
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // takes over what the replaced one held
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    /**
     * @return messages of RealSpyRetransformer from the first error on, once the retransform has ended; before it the
     *         retransformer of an earlier test may still log its end
     */
    private List<MemoryTrapper.TrapperMessage> messagesFromTheFirstError() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() - deadline < 0) {
            List<MemoryTrapper.TrapperMessage> ret = new ArrayList<MemoryTrapper.TrapperMessage>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if ("RealSpyRetransformer".equals(m.getTag())
                        && (!ret.isEmpty() || m.getLogLevel() == ZorkaLogLevel.ERROR)) {
                    ret.add(m);
                }
            }
            if (!ret.isEmpty() && ret.get(ret.size() - 1).getMsg().startsWith("Finished")) {
                return ret;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("the retransform has not ended");
    }

    @Test
    public void classesAreRetransformedOneByOneAndARefusedOneIsLogged() throws Exception {
        jvm.loaded.addAll(Arrays.asList(A, B, C));
        jvm.refused.add(B);
        RealSpyRetransformer retransformer = new RealSpyRetransformer(jvm.instrumentation, config);

        assertTrue(retransformer.retransform(new HashSet<String>(Arrays.asList(A.getName(), B.getName(), C.getName()))));

        List<MemoryTrapper.TrapperMessage> messages = messagesFromTheFirstError();
        assertEquals(Arrays.<List<Class<?>>>asList(Collections.<Class<?>>singletonList(A),
            Collections.<Class<?>>singletonList(B), Collections.<Class<?>>singletonList(C)), jvm.retransformCalls);
        assertEquals(2, messages.size());
        assertEquals(ZorkaLogLevel.ERROR, messages.get(0).getLogLevel());
        assertEquals("Error when trying to retransform class:java.util.HashSet", messages.get(0).getMsg());
        assertEquals("refused: java.util.HashSet", messages.get(0).getE().getMessage());
        assertEquals(ZorkaLogLevel.INFO, messages.get(1).getLogLevel());
        assertEquals("Finished retransforming classes.", messages.get(1).getMsg());
    }
}
