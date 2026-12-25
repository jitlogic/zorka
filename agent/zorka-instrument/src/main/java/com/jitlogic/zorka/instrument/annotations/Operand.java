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
package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * One {@code ${name.step|name.step~len:default}}, split as the text formatter ({@code RecordTemplate}) splits it,
 * with the value keeping its type. Immutable.
 */
final class Operand {

    /** A number literal: digits, optional fraction and exponent. */
    static final Pattern LITERAL = Pattern.compile("\\d+(\\.\\d+)?([eE][+-]?\\d+)?");

    /** A default that is a number: a literal, possibly negative. */
    private static final Pattern NUMBER = Pattern.compile("-?" + LITERAL.pattern());

    /** Per alternative: the name in the record, then the steps of its path. */
    private final String[] names;
    private final String[][] paths;

    /** Longest text, -1: no limit. */
    private final int limit;

    /** Text or number, or null. */
    private final Object def;

    /** Index in the text after the closing brace. */
    private final int end;

    private Operand(String[] names, String[][] paths, int limit, Object def, int end) {
        this.names = names;
        this.paths = paths;
        this.limit = limit;
        this.def = def;
        this.end = end;
    }

    /**
     * @param text       expression or template
     * @param start      index of the {@code $} of a {@code ${}
     * @param knownNames names an alternative may begin with
     */
    static Operand parse(String text, int start, Set<String> knownNames) {
        int inner = start + 2;
        int close = text.indexOf('}', inner);
        if (close < 0) {
            throw error("unclosed ${", start, text);
        }
        String head = text.substring(inner, close);
        String def = null;
        int colon = head.indexOf(':');
        if (colon >= 0) {
            def = head.substring(colon + 1);
            head = head.substring(0, colon);
        }
        int tilde = head.indexOf('~');
        String[] alternatives = (tilde >= 0 ? head.substring(0, tilde) : head).split("\\|");
        if (alternatives.length == 0) {
            throw error("missing name", inner, text);
        }
        String[] names = new String[alternatives.length];
        String[][] paths = new String[alternatives.length][];
        for (int i = 0, at = inner; i < alternatives.length; at += alternatives[i].length() + 1, i++) {
            String[] segments = alternatives[i].split("\\.");
            if (segments.length == 0 || segments[0].isEmpty()) {
                throw error("missing name", at, text);
            }
            if (!knownNames.contains(segments[0])) {
                throw new IllegalArgumentException(error("unknown name '" + segments[0] + "'", at, text).getMessage()
                    + " (known: " + String.join(", ", new TreeSet<String>(knownNames)) + ")");
            }
            names[i] = segments[0];
            paths[i] = Arrays.copyOfRange(segments, 1, segments.length);
        }
        for (int i = 0; i < head.length(); i++) {
            if (Character.isWhitespace(head.charAt(i))) {
                throw error("space inside ${ }", inner + i, text);
            }
        }
        for (int i = 0, at = inner; i < alternatives.length; at += alternatives[i].length() + 1, i++) {
            int step = at + names[i].length() + 1;
            for (String segment : paths[i]) {
                if (segment.isEmpty()) {
                    throw error("empty step", step, text);
                }
                step += segment.length() + 1;
            }
        }
        int limit = tilde >= 0 ? limit(head.substring(tilde + 1), inner + tilde + 1, text) : -1;
        return new Operand(names, paths, limit, def != null ? defaultValue(cut(def, limit)) : null, close + 1);
    }

    /** The length after {@code ~}; anything after a second {@code ~} is ignored. */
    private static int limit(String tail, int at, String text) {
        String length = tail.split("~", -1)[0];
        try {
            int limit = Integer.parseInt(length);
            if (limit >= 0) {
                return limit;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw error("'~' needs a length of 0 or more, not '" + length + "'", at, text);
    }

    /** A parse error; the column is that of {@code index}, counted from 1. */
    static IllegalArgumentException error(String problem, int index, String text) {
        return new IllegalArgumentException(problem + " at " + (index + 1) + " in \"" + text + "\"");
    }

    /** A number when the text looks like one. */
    private static Object defaultValue(String text) {
        return NUMBER.matcher(text).matches() ? number(text) : text;
    }

    /** @param literal digits with an optional sign, fraction and exponent */
    static Number number(String literal) {
        if (literal.indexOf('.') < 0 && literal.indexOf('e') < 0 && literal.indexOf('E') < 0) {
            try {
                return Long.valueOf(literal);
            } catch (NumberFormatException e) {
                // too large for a long
            }
        }
        return Double.valueOf(literal);
    }

    private static String cut(String text, int limit) {
        return limit >= 0 && text.length() > limit ? text.substring(0, limit) : text;
    }

    /** Adds the names the alternatives begin with. */
    void addNamesTo(Set<String> set) {
        Collections.addAll(set, names);
    }

    /** Index in the text after the closing brace. */
    int end() {
        return end;
    }

    /** The operand on the records of calls. */
    Reader bind(Dyn dyn) {
        List<DynView<Object>> views = new ArrayList<DynView<Object>>();
        for (String[] path : paths) {
            views.add(path.length > 0 ? dyn.pathView(path) : null);
        }
        return new Reader(this, views);
    }

    /** Reads the value of an operand from records. Immutable. */
    static final class Reader {

        private final Operand operand;

        /** Per alternative: the way from its value in the record, null when it is that value. */
        private final DynView<Object>[] views;

        @SuppressWarnings("unchecked")
        private Reader(Operand operand, List<DynView<Object>> views) {
            this.operand = operand;
            this.views = views.toArray(new DynView[0]);
        }

        /** The value of the first alternative that has one, else the default, else null. */
        Object value(Map<String, Object> record) {
            Object value = null;
            for (int i = 0; i < views.length && value == null; i++) {
                value = record.get(operand.names[i]);
                if (value != null && views[i] != null) {
                    value = views[i].of(value);
                }
            }
            if (value == null) {
                return operand.def;
            }
            if (operand.limit >= 0 && value instanceof CharSequence) {
                String s = value.toString();
                if (s.length() > operand.limit) {
                    return s.substring(0, operand.limit);
                }
            }
            return value;
        }
    }
}
