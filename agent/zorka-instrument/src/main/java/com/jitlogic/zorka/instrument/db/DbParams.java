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
package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.ModuleConfig;

import java.util.function.BiConsumer;

/**
 * Bind and statement parameter values on DB Spans (SQL, CQL, Cypher, SQL++), one format for every store: attribute
 * {@code db.query.parameter.<key>}, the value as text cut to {@value #MAX_CHARS} characters. Values go only to Span
 * attributes, never to a metric label, Zabbix key or log line; without {@link #enabled} a Module registers no
 * parameter Probe and reads no value.
 */
public final class DbParams {

    /** The most characters of a value. */
    public static final int MAX_CHARS = 256;
    /** The most values of one statement or Span. */
    public static final int MAX_VALUES = 32;

    private static final String PREFIX = "db.query.parameter.";
    private static final String[] INDEX_KEYS = new String[MAX_VALUES];

    static {
        for (int i = 0; i < MAX_VALUES; i++) {
            INDEX_KEYS[i] = PREFIX + i;
        }
    }

    private DbParams() {
    }

    /** @return true when parameter values are attached ({@code sql.params}, default no) */
    public static boolean enabled(ModuleConfig config) {
        return config.bool("sql.params", false);
    }

    /** @return {@code db.query.parameter.<index>} (0-based) or null for an index outside 0..31 */
    public static String key(int index) {
        return index >= 0 && index < MAX_VALUES ? INDEX_KEYS[index] : null;
    }

    /** @return {@code db.query.parameter.<name>}, or null for a null or blank name */
    public static String key(String name) {
        return name == null || name.trim().isEmpty() ? null : PREFIX + name;
    }

    /**
     * @return the text of a value: {@code String.valueOf} for strings, numbers, booleans, characters, dates and
     *         {@code java.time} values, {@code null} for null, {@code [<class name>]} for anything else (its
     *         {@code toString()} is never called); cut to {@value #MAX_CHARS} characters. Never throws.
     */
    public static String format(Object v) {
        if (v == null) {
            return "null";
        }
        String s;
        try {
            if (v instanceof CharSequence || v instanceof Number || v instanceof Boolean || v instanceof Character
                    || v instanceof java.util.Date || v.getClass().getName().startsWith("java.time.")) {
                s = String.valueOf(v);
            } else {
                s = "[" + v.getClass().getName() + "]";
            }
        } catch (Throwable e) {
            s = "[" + v.getClass().getName() + "]";
        }
        return s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS) : s;
    }

    /**
     * Parameter values of one statement or Span (mutable, not thread-safe): at most {@value #MAX_VALUES} keys in
     * insertion order, formatted on set; a later value of a key replaces the earlier one in place.
     */
    public static final class Values {

        private final String[] names = new String[MAX_VALUES];
        private final String[] values = new String[MAX_VALUES];
        private int size;

        /** Sets the value of an index (ignored outside 0..31). */
        public void set(int index, Object value) {
            put(key(index), value);
        }

        /** Sets the value of a name (ignored for a null or blank name). */
        public void set(String name, Object value) {
            put(key(name), value);
        }

        private void put(String key, Object value) {
            if (key == null) {
                return;
            }
            for (int i = 0; i < size; i++) {
                if (names[i].equals(key)) {
                    values[i] = format(value);
                    return;
                }
            }
            if (size < MAX_VALUES) {
                names[size] = key;
                values[size] = format(value);
                size++;
            }
        }

        public void clear() {
            for (int i = 0; i < size; i++) {
                names[i] = null;
                values[i] = null;
            }
            size = 0;
        }

        public int size() {
            return size;
        }

        /** Gives each (attribute name, value) in insertion order. */
        public void forEach(BiConsumer<String, String> action) {
            for (int i = 0; i < size; i++) {
                action.accept(names[i], values[i]);
            }
        }
    }
}
