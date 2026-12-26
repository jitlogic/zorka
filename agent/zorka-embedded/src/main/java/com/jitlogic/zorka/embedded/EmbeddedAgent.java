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

    /*
     * The keys of the start request (Agent design § 5, "The two entries"). The caller is loaded by another class
     * loader and has only the JDK types of the request, so these are compile-time constants.
     */

    /** {@code Map<String, String>}: {@code zorka.*} names as written, values resolved by Spring. */
    public static final String PROPERTIES = "properties";
    /** {@code Map<String, String>}: {@code ZORKA_*} variables without a property of that name. */
    public static final String ENVIRONMENT = "environment";
    /** {@code Map<String, String>}: values the caller knows, by Agent key. */
    public static final String DEFAULTS = "defaults";
    /** {@code Set<String>}: URI patterns of the Spring Adapter's own pages. */
    public static final String OWN_PATHS = "ownPaths";
    /** {@code Set<String>}: outputs that the application's side expects to register. */
    public static final String EXPECTED = "expected";
    /** {@code String}: name of the application, for messages. */
    public static final String APPLICATION = "application";
    /** {@code Integer}: protocol version of the caller. */
    public static final String PROTOCOL = "protocol";
    /** {@code JarFile}: the open Runtime. */
    public static final String RESOURCES = "resources";

    /** Prefix of the keys of the Spring Adapter: they never reach the Agent. */
    public static final String ADAPTER_PREFIX = "zorka.adapter.";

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
