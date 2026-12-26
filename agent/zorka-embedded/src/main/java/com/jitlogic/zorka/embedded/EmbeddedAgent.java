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

import java.lang.instrument.Instrumentation;
import java.util.Map;

/**
 * Entry of the Embedded Agent, called by the application that it runs in. It does not start anything yet.
 */
public final class EmbeddedAgent {

    private EmbeddedAgent() {
    }

    /**
     * Starts the Agent.
     *
     * @return null when the Agent runs, else the reason in one line
     */
    public static String start(Instrumentation instrumentation, Map<String, Object> request) {
        return "the Embedded Agent cannot start yet";
    }
}
