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

import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.function.Consumer;

/**
 * The start sequence of the agent, from its configuration on: the same for every entry point.
 */
public final class AgentInstaller {

    private AgentInstaller() {
    }

    /**
     * Starts the agent. An exception reaches the caller; nothing is undone.
     *
     * @param catalogs     built-in Module Catalogs, in order
     * @param sink         gets the lines about opened JDK packages
     * @param afterModules run when the Modules have started, with {@code spy = no} too; may be null
     * @return the started agent
     */
    public static AgentInstance install(Instrumentation instrumentation, AgentConfig config,
                                        List<ModuleCatalog> catalogs, SpyRetransformer retransformer,
                                        Consumer<String> sink, Consumer<AgentInstance> afterModules) {

        if (config.boolCfg("spy.reflection.enabled", false)) {
            SpyClassLookup.INSTANCE = new SpyClassLookup();
        } else {
            SpyClassLookup.INSTANCE = new SpyClassLookup(instrumentation);
        }

        AgentInstance instance = new AgentInstance(config, retransformer, catalogs);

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
}
