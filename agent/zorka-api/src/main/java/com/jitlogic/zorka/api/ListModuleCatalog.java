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

import java.util.List;
import java.util.Map;

/**
 * The catalog {@link ModuleCatalog#of(ModuleCatalog.Entry...)} returns. A named class and not a lambda: the agent
 * jar is relocated by a tool that rewrites class files, and an old ASM in such a tool can write the MethodHandle of
 * a lambda in an interface as a Methodref, which the JVM rejects (IncompatibleClassChangeError). A named class does
 * not depend on how the tool writes such handles.
 */
final class ListModuleCatalog implements ModuleCatalog {

    private final List<Entry> entries;
    private final Map<String, String> aliases;

    /**
     * @param entries the unmodifiable list of entries
     * @param aliases the unmodifiable map of aliases
     */
    ListModuleCatalog(List<Entry> entries, Map<String, String> aliases) {
        this.entries = entries;
        this.aliases = aliases;
    }

    @Override
    public Map<String, String> aliases() {
        return aliases;
    }

    @Override
    public List<Entry> entries() {
        return entries;
    }
}
