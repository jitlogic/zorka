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
 * A named set of Probes a Module registers together, switched on and off as one by configuration: the key
 * {@code <name>.instrument} when set, else on, or for an {@linkplain ModuleContext#optionalGroup optional} group
 * the key {@code instrument.optional} (default {@code no}). A group is shared by name: every Module declaring the
 * same name gets the same key and the same state.
 */
public interface ProbeGroup {

    /** @return name of the group, as given to {@link ModuleContext#group(String)}. */
    String name();

    /** @return true for a group declared with {@link ModuleContext#optionalGroup(String)}. */
    boolean optional();

    /** @return true when the group is on in the configuration, read at call time. */
    boolean enabled();

    /**
     * Registers the definitions as {@link Spy#add(SpyDefinition...)} does, and makes them belong to this group;
     * when the group is off, registers nothing.
     *
     * @param sdefs definitions to register
     * @throws IllegalArgumentException when a definition already belongs to another group
     */
    void add(SpyDefinition... sdefs);

    /**
     * @return declares metrics that belong to this group: while the group is off (read at each declaration) every
     *         declaration returns an inert handle, nothing is stored or exported and Spy processors given such a
     *         handle pass records through
     */
    Metrics metrics();
}
