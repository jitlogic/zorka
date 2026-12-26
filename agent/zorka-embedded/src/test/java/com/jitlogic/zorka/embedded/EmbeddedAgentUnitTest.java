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

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.Collections;

import static org.junit.Assert.*;

public class EmbeddedAgentUnitTest {

    /** The placeholder has no use for the instrumentation: any call of it fails the test. */
    private static final Instrumentation UNTOUCHABLE = (Instrumentation) Proxy.newProxyInstance(
            EmbeddedAgentUnitTest.class.getClassLoader(), new Class<?>[] {Instrumentation.class},
            (proxy, method, args) -> {
                throw new AssertionError("called: " + method.getName());
            });

    @Test
    public void startReturnsOneLineSayingWhyTheAgentDoesNotRun() {
        String reason = EmbeddedAgent.start(UNTOUCHABLE, Collections.<String, Object>emptyMap());

        assertNotNull("null means that the Agent runs", reason);
        assertFalse("empty reason", reason.trim().isEmpty());
        assertFalse("more than one line: " + reason, reason.contains("\n") || reason.contains("\r"));
    }
}
