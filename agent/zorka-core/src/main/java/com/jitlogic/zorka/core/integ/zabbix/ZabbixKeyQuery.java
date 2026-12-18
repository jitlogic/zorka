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

package com.jitlogic.zorka.core.integ.zabbix;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A parsed Zabbix Key request: {@code name[arg, "quoted arg", ...]}. The key name has {@code __} replaced by
 * {@code .}. Arguments stay text here; {@link ZabbixKeyArgs} converts them to the types of a key method.
 */
public final class ZabbixKeyQuery {

    private static final String SYNTAX = "invalid key syntax";

    /** One argument token: its text (without quotes) and whether it was quoted. */
    public static final class Arg {
        private final String text;
        private final boolean quoted;

        Arg(String text, boolean quoted) {
            this.text = text;
            this.quoted = quoted;
        }

        public String text() {
            return text;
        }

        public boolean quoted() {
            return quoted;
        }
    }

    private final String name;
    private final List<Arg> args;

    private ZabbixKeyQuery(String name, List<Arg> args) {
        this.name = name;
        this.args = Collections.unmodifiableList(args);
    }

    public String name() {
        return name;
    }

    public List<Arg> args() {
        return args;
    }

    /**
     * Parses a request.
     *
     * @param request request text as sent by the Zabbix server
     * @param prefix  value of {@code zorka.prefix} or null
     * @return the query, or null when the prefix rejects the request
     * @throws ZabbixKeyException {@code invalid key syntax}
     */
    public static ZabbixKeyQuery parse(String request, String prefix) {
        String s = request.trim();
        int br = s.indexOf('[');
        String name = (br < 0 ? s : s.substring(0, br)).trim().replace("__", ".");
        if (name.isEmpty()) {
            throw new ZabbixKeyException(SYNTAX);
        }

        List<Arg> args = new ArrayList<Arg>();
        if (br >= 0) {
            parseArgs(s, br + 1, args);
        }

        if (prefix != null) {
            if (br < 0 || args.isEmpty()) {
                return null;
            }
            String first = args.get(0).text();
            if (!prefix.equals(first) && !"*".equals(first)) {
                return null;
            }
            args.remove(0);
        }

        return new ZabbixKeyQuery(name, args);
    }

    /** Parses tokens from {@code pos} (just after '[') to the closing ']' that must end the string. */
    private static void parseArgs(String s, int pos, List<Arg> args) {
        int n = s.length();
        pos = skipBlanks(s, pos);

        if (pos < n && s.charAt(pos) == ']') {
            end(s, pos + 1);
            return;
        }

        while (true) {
            pos = skipBlanks(s, pos);
            if (pos >= n) {
                throw new ZabbixKeyException(SYNTAX);
            }

            if (s.charAt(pos) == '"') {
                int close = s.indexOf('"', pos + 1);
                if (close < 0) {
                    throw new ZabbixKeyException(SYNTAX);
                }
                args.add(new Arg(s.substring(pos + 1, close), true));
                pos = skipBlanks(s, close + 1);
                if (pos >= n || (s.charAt(pos) != ',' && s.charAt(pos) != ']')) {
                    throw new ZabbixKeyException(SYNTAX);
                }
            } else {
                int start = pos;
                while (pos < n && s.charAt(pos) != ',' && s.charAt(pos) != ']') {
                    if (s.charAt(pos) == '[') {
                        throw new ZabbixKeyException(SYNTAX);
                    }
                    pos++;
                }
                if (pos >= n) {
                    throw new ZabbixKeyException(SYNTAX);
                }
                args.add(new Arg(s.substring(start, pos).trim(), false));
            }

            if (s.charAt(pos) == ']') {
                end(s, pos + 1);
                return;
            }
            pos++; // ','
        }
    }

    private static void end(String s, int pos) {
        if (skipBlanks(s, pos) < s.length()) {
            throw new ZabbixKeyException(SYNTAX);
        }
    }

    private static int skipBlanks(String s, int pos) {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
            pos++;
        }
        return pos;
    }
}
