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
import java.util.Set;
import java.util.function.Predicate;

/**
 * Read-only view of the agent configuration for a Module. Every getter takes an explicit default: a Module reads
 * its own keys with its own defaults, and obtains the defaults of another Module through that Module's accessors.
 *
 * <p>Getters behave as the configuration getters of earlier agent versions did: values are trimmed, a missing
 * key gives the default, and a value that does not parse as the requested type is reported in the agent log
 * and gives the default.</p>
 */
public interface ModuleConfig {

    /** @return true when the key has a non-blank value. */
    boolean has(String key);

    /** @return the value of the key, or {@code def} when there is none. */
    String string(String key, String def);

    /** @return the value as a boolean ({@code yes} or {@code true}, {@code no} or {@code false}, any case), or {@code def}. */
    boolean bool(String key, boolean def);

    /** @return the value as an int, or {@code def}. */
    int intValue(String key, int def);

    /** @return the value as a long, or {@code def}. */
    long longValue(String key, long def);

    /** @return the value as a long, where a suffix {@code k}, {@code m}, {@code g} or {@code t} (any case) multiplies by 1024, 1024^2, 1024^3 or 1024^4, or {@code def}. */
    long kilo(String key, long def);

    /**
     * @return the value as a comma separated list of trimmed, non-empty items; {@code def} (in order) when the
     *         key is missing.
     */
    List<String> list(String key, String... def);

    /** @return the items of {@link #list(String, String...)} as a set; empty when the key is missing. */
    Set<String> set(String key);

    /**
     * @return all entries whose key starts with {@code prefix} and a dot, keyed by the rest of the key. Empty
     *         when there are none.
     */
    Map<String, String> map(String prefix);

    /**
     * Builds a string matcher from two list keys: the includes in {@code includesKey}, the excludes in
     * {@code excludesKey}. An item starting with {@code ~} is a regular expression, any other item must equal the
     * string exactly. An exclude wins over an include; when there are no includes, everything not excluded matches.
     *
     * @return predicate over the string to match
     */
    Predicate<String> matcher(String includesKey, String excludesKey);

    /**
     * Declares a key obsolete: when the configuration has it (a blank value too), logs one WARN
     * {@code Configuration key '<key>' is obsolete and ignored: <hint>} per key and agent start or reload, however
     * many Modules declare it. It is not a configuration error and the value is not read.
     *
     * @param key  configuration key that no longer has any effect
     * @param hint what happens instead, in a few words
     */
    void obsolete(String key, String hint);
}
