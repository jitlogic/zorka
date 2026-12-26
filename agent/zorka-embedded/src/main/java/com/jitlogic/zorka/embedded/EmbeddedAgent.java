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

import com.jitlogic.zorka.core.AgentInstance;

import java.lang.instrument.Instrumentation;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry of the Embedded Agent, called by the application that it runs in, and the guard: one Agent per JVM. Until the
 * guard has passed only JDK types may be used here, in static fields too: next to a Standalone Agent every common class
 * comes from the jar of that one, which may be another version. {@link EmbeddedStart} does the rest.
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

    /** Answer of {@link #start}: another start came first in this JVM, whether it succeeded, failed or still runs. */
    public static final String ALREADY_STARTED = "the Embedded Agent was started in this JVM before";
    /** Answer of {@link #start}: a Standalone Agent is attached to this JVM. */
    public static final String STANDALONE_PRESENT = "a Standalone Agent is attached to this JVM";

    /** Set by the first start that is not refused, for good: a failed one is not tried again. */
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    private EmbeddedAgent() {
    }

    /**
     * Starts the Agent. Called on a thread that the caller created before any class of the application was on a stack;
     * the threads of the Agent inherit from it. Never throws.
     *
     * @param request see the keys of this class; {@link #RESOURCES} stays open for the life of the JVM
     * @return null when the Agent runs; {@link #ALREADY_STARTED} or {@link #STANDALONE_PRESENT} when the start was refused,
     *         with nothing touched and nothing printed; else the reason, in one line, why the start failed, which has been
     *         printed already, unless there was no memory left to print it
     */
    public static String start(Instrumentation instrumentation, Map<String, Object> request) {
        long begin = System.nanoTime();
        // First, so that this refusal does not set the flag.
        if (isStandaloneAgentPresent()) {
            return STANDALONE_PRESENT;
        }
        if (!STARTED.compareAndSet(false, true)) {
            return ALREADY_STARTED;
        }
        try {
            return EmbeddedStart.run(instrumentation, request, begin);
        } catch (Throwable e) {
            // EmbeddedStart could not be linked, or could not handle its failure.
            return failed(e);
        }
    }

    /**
     * Prints the message and returns the reason, as {@code EmbeddedStart} does, but with JDK types only: the classes that
     * it needs for that may be the ones that are missing. Silent only when printing fails too, for example without memory.
     */
    private static String failed(Throwable e) {
        String reason = "the start failed, and the reason cannot be read";
        try {
            reason = e.getClass().getName();
            reason = e.toString().replaceAll("[\\r\\n]+", " ");
        } catch (Throwable ignored) {
            // what is known until here has to do
        }
        try {
            System.out.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())
                    + " ERROR zorka Zorka did not start: " + reason + ". The application runs without Zorka.");
            e.printStackTrace(System.out);
        } catch (Throwable ignored) {
            // nothing more can be done; the caller gets the reason
        }
        return reason;
    }

    /** The Runtime never has this class. The system loader finds it on the bootstrap search too. */
    private static boolean isStandaloneAgentPresent() {
        try {
            Class.forName("com.jitlogic.zorka.agent.AgentMain", false, ClassLoader.getSystemClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (LinkageError e) {
            return true; // it is there, though broken
        }
    }

    /** @return the running Agent, null unless a start succeeded */
    static AgentInstance agent() {
        return EmbeddedStart.agent();
    }
}
