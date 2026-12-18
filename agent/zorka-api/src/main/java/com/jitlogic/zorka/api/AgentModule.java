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

/**
 * Base of every Module: a unit of agent functionality (instrumentation of a library, a metrics source, ...).
 *
 * <p>The constructor does all the setup: it reads configuration, registers instrumentation and schedules tasks
 * through its {@link ModuleContext}. A constructor uses application class <em>names</em> only (in strings): it
 * never loads application classes, with {@code Class.forName}, class literals or reflection, because it may run
 * in the middle of an application class load.</p>
 *
 * <p>Modules are created by a {@link ModuleFactory} of a {@link ModuleCatalog}.</p>
 */
public abstract class AgentModule {

    protected final ModuleContext ctx;

    /**
     * @param ctx context of this Module
     * @throws NullPointerException when {@code ctx} is null
     */
    protected AgentModule(ModuleContext ctx) {
        if (ctx == null) {
            throw new NullPointerException("ctx");
        }
        this.ctx = ctx;
    }

    /** @return id of this Module, as in its catalog entry. */
    public final String id() {
        return ctx.moduleId();
    }

    /**
     * Called when the agent stops or reloads, after the other Modules that required this one have stopped.
     * Actions registered with {@link ModuleContext#onStop(AutoCloseable)} run after it. Does nothing by default.
     */
    public void stop() {
    }
}
