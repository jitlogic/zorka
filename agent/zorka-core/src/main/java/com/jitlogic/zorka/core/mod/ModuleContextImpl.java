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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.mod;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Jmx;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.dyn.DynImpl;

import java.util.Map;

/**
 * Context of one Module in a {@link ModuleRegistry}.
 */
public class ModuleContextImpl implements ModuleContext {

    private final ModuleRegistry registry;
    private final ModuleSlot slot;
    private final ModuleLog log;
    private volatile Spy spy;
    private final Metrics metrics;

    public ModuleContextImpl(ModuleRegistry registry, ModuleSlot slot) {
        this.registry = registry;
        this.slot = slot;
        this.log = new ModuleLogImpl(slot.id());
        this.metrics = new SlotMetrics(registry, slot, null);
    }

    @Override
    public String moduleId() {
        return slot.id();
    }

    @Override
    public ModuleConfig config() {
        return registry.configView();
    }

    @Override
    public Map<String, String> agentAttrs() {
        return registry.agentAttrs();
    }

    @Override
    public Spy spy() {
        return spyFacade();
    }

    /** The only way the Module reaches {@link Spy}: the place to wrap its spy definitions. */
    protected Spy spyFacade() {
        Spy s = spy;
        if (s == null) {
            s = slot.faults().guard(registry.spyLib(), slot::onStop);
            spy = s;
        }
        return s;
    }

    @Override
    public ProbeGroup group(String name) {
        return declareGroup(name, false);
    }

    @Override
    public ProbeGroup optionalGroup(String name) {
        return declareGroup(name, true);
    }

    private ProbeGroup declareGroup(String name, boolean optional) {
        ProbeGroupImpl.checkName(name);
        registry.declareGroup(name, optional, slot.id());
        return slot.declareGroup(new ProbeGroupImpl(this, name, optional));
    }

    @Override
    public Metrics metrics() {
        return metrics;
    }

    @Override
    public Tracer tracer() {
        return registry.tracerLib();
    }

    @Override
    public Jmx jmx() {
        return registry.jmxLib();
    }

    @Override
    public Dyn dyn() {
        return DynImpl.instance();
    }

    @Override
    public ModuleLog log() {
        return log;
    }

    @Override
    public <T extends AgentModule> T require(Class<T> moduleClass) {
        return registry.require(moduleClass);
    }

    @Override
    public void onStop(AutoCloseable action) {
        if (action == null) {
            throw new NullPointerException("action");
        }
        slot.onStop(action);
    }

    @Override
    public TaskHandle schedule(Runnable task, long intervalMillis, long delayMillis) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        ScheduledTask handle = ScheduledTask.schedule(wrapTask(task), intervalMillis, delayMillis);
        onStop(handle);
        return handle;
    }

    /** Every task the Module schedules passes here: the place to guard it. */
    protected Runnable wrapTask(Runnable task) {
        return slot.faults().guard(task);
    }

    /** @return the agent instance behind this context (for agent-internal Modules only) */
    public AgentInstance agentInstance() {
        return registry.agentInstance();
    }

    ModuleRegistry registry() {
        return registry;
    }

    public ModuleSlot slot() {
        return slot;
    }
}
