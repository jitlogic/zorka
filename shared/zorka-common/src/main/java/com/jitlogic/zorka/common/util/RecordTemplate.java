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
package com.jitlogic.zorka.common.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * A template of {@link ObjectInspector#substitute(String, Map)} parsed once, for callers that render the same text on
 * every call: {@link #render(Map)} gives what {@code substitute} gives, without a regex and without looking up the
 * attributes by name on each call (see {@link AttrPath}). Safe for several threads.
 */
public final class RecordTemplate {

    private final String text;

    /** The text around the expressions, one more than there are expressions. */
    private final String[] literals;

    /** {@code null}: the template cannot be parsed ahead and each render is left to {@code substitute}. */
    private final Expression[] expressions;

    private RecordTemplate(String text, String[] literals, Expression[] expressions) {
        this.text = text;
        this.literals = literals;
        this.expressions = expressions;
    }

    /**
     * Never throws: a malformed template fails (or not) on {@link #render(Map)}, as it does with {@code substitute}.
     *
     * @param text template text
     * @return compiled template
     */
    public static RecordTemplate of(String text) {
        try {
            Matcher m = ObjectInspector.reVarSubstPattern.matcher(text);
            List<String> literals = new ArrayList<String>();
            List<Expression> expressions = new ArrayList<Expression>();
            int end = 0;
            while (m.find()) {
                literals.add(text.substring(end, m.start()));
                expressions.add(Expression.parse(m.group(1)));
                end = m.end();
            }
            literals.add(text.substring(end));
            return new RecordTemplate(text, literals.toArray(new String[0]), expressions.toArray(new Expression[0]));
        } catch (RuntimeException e) {
            return new RecordTemplate(text, null, null);
        }
    }

    /**
     * @param record spy record to be substituted
     * @return the template with its expressions filled with values from the record
     */
    public String render(Map<String, Object> record) {
        if (expressions == null) {
            return ObjectInspector.substitute(text, record);
        }
        if (expressions.length == 0) {
            return text;
        }
        if (expressions.length == 1 && literals[0].isEmpty() && literals[1].isEmpty()) {
            return expressions[0].eval(record);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < expressions.length; i++) {
            sb.append(literals[i]).append(expressions[i].eval(record));
        }
        return sb.append(literals[expressions.length]).toString();
    }

    /**
     * @return the template text
     */
    @Override
    public String toString() {
        return text;
    }

    /** One {@code ${a.b|c~len:default}}. */
    private static final class Expression {

        /** Per alternative the record key, and the attributes read from its value. */
        private final String[] keys;
        private final AttrPath[] paths;
        private final String def;
        private final Integer len;

        private Expression(String[] keys, AttrPath[] paths, String def, Integer len) {
            this.keys = keys;
            this.paths = paths;
            this.def = def;
            this.len = len;
        }

        /** Splits as {@code substitute} does; throws where the expression has to be left to it. */
        private static Expression parse(String expr) {
            String def = null;
            if (expr.contains(":")) {
                String[] s = expr.split(":", 2);
                expr = s[0];
                def = s[1];
            }
            Integer len = null;
            if (expr.contains("~")) {
                String[] s = expr.split("~");
                expr = s[0];
                len = Integer.parseInt(s[1]);
            }
            String[] exps = expr.split("\\|");
            String[] keys = new String[exps.length];
            AttrPath[] paths = new AttrPath[exps.length];
            for (int i = 0; i < exps.length; i++) {
                String[] segs = exps[i].split("\\.");
                if (segs.length == 0) {
                    throw new IllegalArgumentException("No attribute name in: " + exps[i]);
                }
                keys[i] = segs[0];
                paths[i] = AttrPath.of((Object[]) Arrays.copyOfRange(segs, 1, segs.length));
            }
            return new Expression(keys, paths, def, len);
        }

        private String eval(Map<String, Object> record) {
            Object val = null;
            for (int i = 0; i < keys.length && val == null; i++) {
                val = paths[i].read(record.get(keys[i]));
            }
            String s = ZorkaUtil.castString(val != null ? val : def);
            // length() is taken with no limit too: a toString() that returns null throws here, as in substitute
            int length = s.length();
            return len != null && length > len ? s.substring(0, len) : s;
        }
    }
}
