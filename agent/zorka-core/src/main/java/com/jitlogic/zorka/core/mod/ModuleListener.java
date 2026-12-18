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

/**
 * Observes Module Registries of an agent. Errors thrown by a listener are logged and ignored.
 */
public interface ModuleListener {

    /**
     * Called right after the constructor of a Module succeeded, before it is returned to whoever asked for it.
     * Runs under the registry lock.
     */
    default void created(String id, AgentModule module) {
    }

    /**
     * Called right after the constructor of a Module succeeded (what the registry calls); delegates to
     * {@link #created(String, AgentModule)}. Runs under the registry lock.
     */
    default void created(ModuleSlot slot) {
        created(slot.id(), slot.module());
    }

    /** Called after a registry stopped all its Modules. */
    default void stopped(ModuleRegistry registry) {
    }
}
