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

package com.jitlogic.zorka.core;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.spy.SpyRetransformer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.function.Consumer;

/**
 * The start sequence of the agent, from its configuration on: the same for every entry point.
 */
public final class AgentInstaller {

    private static final Logger log = LoggerFactory.getLogger(AgentInstaller.class);

    private AgentInstaller() {
    }

    /**
     * Starts the agent. An exception reaches the caller; nothing is undone, see {@link #undo}.
     *
     * @param catalogs     built-in Module Catalogs, in order
     * @param sink         gets the lines about opened JDK packages
     * @param afterModules run when the Modules have started, with {@code spy = no} too; may be null
     * @return the started agent
     */
    public static AgentInstance install(Instrumentation instrumentation, AgentConfig config,
                                        List<ModuleCatalog> catalogs, SpyRetransformer retransformer,
                                        Consumer<String> sink, Consumer<AgentInstance> afterModules) {
        return install(instrumentation, config, catalogs, retransformer, sink, afterModules, null);
    }

    /**
     * As the other form, for a caller that calls {@link #undo} after an exception.
     *
     * @param created gets the agent as soon as it exists, before anything of it is active; may be null
     */
    public static AgentInstance install(Instrumentation instrumentation, AgentConfig config,
                                        List<ModuleCatalog> catalogs, SpyRetransformer retransformer,
                                        Consumer<String> sink, Consumer<AgentInstance> afterModules,
                                        Consumer<AgentInstance> created) {

        if (config.boolCfg("spy.reflection.enabled", false)) {
            SpyClassLookup.INSTANCE = new SpyClassLookup();
        } else {
            SpyClassLookup.INSTANCE = new SpyClassLookup(instrumentation);
        }

        AgentInstance instance = new AgentInstance(config, retransformer, catalogs);

        if (created != null) {
            created.accept(instance);
        }

        config.initLoggers();

        // Before the Modules start: a definition they add retransforms the matching classes that are loaded already,
        // which does nothing until the transformer is registered.
        if (config.boolCfg("spy", true)) {
            JdkModuleOpener.open(instrumentation, sink, JdkModuleOpener.PACKAGES);
            MainSubmitter.setSubmitter(instance.getSubmitter());
            MainSubmitter.setTracer(instance.getTracer());
            // Last: no woven class runs without submitter and tracer.
            instrumentation.addTransformer(instance.getClassTransformer(), true);
        }

        instance.startModules();

        if (afterModules != null) {
            afterModules.accept(instance);
        }

        return instance;
    }

    /**
     * Leaves nothing of an agent active whose {@link #install} threw, however far it came. Classes woven meanwhile keep
     * their code, which does nothing afterwards. Never throws; a step that fails does not keep the next ones from running.
     *
     * @param instance the agent that {@code install} gave to {@code created}
     */
    public static void undo(Instrumentation instrumentation, AgentInstance instance) {
        // First: no further class is woven. Creates the transformer and its tracer when they do not exist yet, and
        // shutdown() needs the tracer.
        undoStep(() -> instrumentation.removeTransformer(instance.getClassTransformer()));
        undoStep(instance::shutdown);
        // Last: AgentInstance sets the tracer here when it creates it.
        undoStep(() -> {
            MainSubmitter.setSubmitter(null);
            MainSubmitter.setTracer(null);
        });
    }

    private static void undoStep(Runnable step) {
        try {
            step.run();
        } catch (Throwable e) {
            log.debug("Error undoing the start of the agent", e);
        }
    }
}
