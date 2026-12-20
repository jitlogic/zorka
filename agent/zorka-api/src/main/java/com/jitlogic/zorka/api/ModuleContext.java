/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.api;

import java.util.Map;

/**
 * What a Module gets from the agent: its configuration, the DSL libraries and the means to depend on other
 * Modules and to clean up. One context per Module; the Module's constructor receives it.
 */
public interface ModuleContext {

    /** @return id of the Module this context belongs to. */
    String moduleId();

    /** @return read-only configuration. */
    ModuleConfig config();

    /**
     * @return read-only attributes describing this agent ({@code agent.attrs.*} of the configuration, plus
     *         {@code process.pid} and {@code host.name}); built per agent start.
     */
    Map<String, String> agentAttrs();

    /** @return the Spy instrumentation DSL. */
    Spy spy();

    /**
     * Declares a Probe Group that is on by default (switch: {@code <name>.instrument}). Calling it again with the
     * same name returns the same group.
     *
     * @param name lower case letters and digits, parts separated by {@code .}, {@code _} or {@code -}
     *             (e.g. {@code http.server})
     * @throws IllegalArgumentException when the name is invalid
     * @throws ModuleException when the name was declared as an optional group (or the other way round) by any Module
     *                         of this agent start
     */
    ProbeGroup group(String name);

    /**
     * Declares an Optional Probe Group, off by default (switches: {@code <name>.instrument},
     * {@code instrument.optional}). Otherwise as {@link #group(String)}.
     */
    ProbeGroup optionalGroup(String name);

    /** @return declares the metrics of this Module (metrics of a Probe Group: {@link ProbeGroup#metrics()}). */
    Metrics metrics();

    /** @return the tracer DSL. */
    Tracer tracer();

    /** @return JMX access. */
    Jmx jmx();

    /** @return safe access to members of application objects. */
    Dyn dyn();

    /** @return log of this Module. */
    ModuleLog log();

    /**
     * Returns another Module, creating it first (and, depth first, its own requirements) when it does not exist
     * yet. Call it from the constructor to depend on a Module.
     *
     * @param moduleClass class of the required Module; it is matched with catalog entries by name, so the class
     *                    is not loaded by the registry
     * @return the Module
     * @throws ModuleException when the Module is unknown, failed to start or is part of a dependency cycle
     */
    <T extends AgentModule> T require(Class<T> moduleClass);

    /**
     * Registers an action to run when this Module stops. Actions run in reverse order of registration, after
     * {@link AgentModule#stop()}; an action that throws is logged and the others still run.
     */
    void onStop(AutoCloseable action);

    /**
     * Schedules a task at a fixed rate; it is cancelled when this Module stops.
     *
     * @param task           task to run
     * @param intervalMillis time between starts
     * @param delayMillis    delay of the first start
     * @return handle to cancel the task
     */
    TaskHandle schedule(Runnable task, long intervalMillis, long delayMillis);
}
