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

package com.jitlogic.zorka.common.util;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Properties that {@link ZorkaConfig} puts over its bundled defaults: a copy of the input, either ordinary (the
 * {@code ${...}} forms work in its values) or literal (values are taken as they are).
 */
public final class ConfigLayer {

    private final Map<String, String> props;
    private final boolean literal;

    private ConfigLayer(Map<String, String> props, boolean literal) {
        this.props = props;
        this.literal = literal;
    }

    /** @return an ordinary layer: the {@code ${...}} forms of the Agent work in it, as in the bundled file */
    public static ConfigLayer of(Properties props) {
        Map<String, String> copy = new LinkedHashMap<String, String>();
        for (String key : props.stringPropertyNames()) {
            copy.put(key, props.getProperty(key));
        }
        return new ConfigLayer(copy, false);
    }

    /** @return a literal layer: its values are never substituted; entries with a null value are left out */
    public static ConfigLayer literal(Map<String, String> props) {
        Map<String, String> copy = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : props.entrySet()) {
            if (e.getValue() != null) {
                copy.put(e.getKey(), e.getValue());
            }
        }
        return new ConfigLayer(copy, true);
    }

    /**
     * Puts this layer over {@code target}.
     *
     * @param literalKeys keys of {@code target} with a literal value, updated for the keys of this layer
     */
    void putInto(Properties target, Set<String> literalKeys) {
        for (Map.Entry<String, String> e : props.entrySet()) {
            target.setProperty(e.getKey(), e.getValue());
            if (literal) {
                literalKeys.add(e.getKey());
            } else {
                literalKeys.remove(e.getKey());
            }
        }
    }
}
