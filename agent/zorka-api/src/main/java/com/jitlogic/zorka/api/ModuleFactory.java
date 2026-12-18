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
 * Creates a {@link AgentModule}. In a {@link ModuleCatalog} a factory is always a lambda
 * {@code ctx -> new X(ctx)}, never {@code X::new}: the lambda body loads {@code X} only when it runs, so
 * listing a Module in a catalog never loads the classes it depends on.
 */
@FunctionalInterface
public interface ModuleFactory {

    /**
     * Creates the Module; the constructor does all its setup.
     *
     * @param ctx context of the new Module
     * @return the Module
     * @throws Exception when it cannot be created; the agent logs it and goes on without the Module
     */
    AgentModule create(ModuleContext ctx) throws Exception;
}
