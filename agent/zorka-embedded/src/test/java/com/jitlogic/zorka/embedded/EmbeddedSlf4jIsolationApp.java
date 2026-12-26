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

import com.jitlogic.zorka.agent.Slf4jIsolationApp;

/**
 * The forked JVM of {@link EmbeddedSlf4jIsolationIT}, with the Runtime jar on the bootstrap class path. The Runtime
 * cannot start yet, so this class uses its slf4j itself (by reflection, as an application never links to it), then
 * runs {@link Slf4jIsolationApp}, and at last prints what the logger factory of the Runtime got: below
 * {@link #SEPARATOR}, as there is no agent log.
 */
public class EmbeddedSlf4jIsolationApp {

    static final String SEPARATOR = "---- lines of the Runtime ----";

    static final String LINE = "a line of the Runtime";

    private static final String SLF4J = "com.jitlogic.zorka.deps.slf4j.";

    public static void main(String[] args) throws Exception {
        Class<?> factory = runtimeClass("LoggerFactory");
        System.out.println("RUNTIME-LOGGER-FACTORY "
                + factory.getMethod("getILoggerFactory").invoke(null).getClass().getName());
        Object logger = factory.getMethod("getLogger", String.class)
                .invoke(null, EmbeddedSlf4jIsolationApp.class.getName());
        runtimeClass("Logger").getMethod("info", String.class).invoke(logger, LINE);

        Slf4jIsolationApp.main(args);

        // until a trapper is set, the factory keeps its lines: the new trapper gets them
        System.out.println(SEPARATOR);
        Class<?> zorka = runtimeClass("impl.ZorkaLoggerFactory");
        zorka.getMethod("swapTrapper", runtimeClass("impl.ZorkaTrapper")).invoke(
                zorka.getMethod("getInstance").invoke(null),
                runtimeClass("impl.ConsoleTrapper").getConstructor().newInstance());
    }

    /** A class of the relocated slf4j, from the bootstrap loader only. */
    private static Class<?> runtimeClass(String name) throws ClassNotFoundException {
        return Class.forName(SLF4J + name, true, null);
    }
}
