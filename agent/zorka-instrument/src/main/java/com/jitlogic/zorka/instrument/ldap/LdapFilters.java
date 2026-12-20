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
package com.jitlogic.zorka.instrument.ldap;

/**
 * Sanitises LDAP search filters (RFC 4515) for the attribute {@code db.query.text}: every assertion value becomes
 * {@code ?}, so no user name, secret or other value of a filter is recorded.
 */
public final class LdapFilters {

    private LdapFilters() {
    }

    /**
     * Sanitises a filter: the value of every equality, approx, {@code >=}, {@code <=}, substring and extensible match
     * becomes {@code ?} (JNDI {@code {n}} placeholders too); a presence test {@code (attr=*)} stays. Attribute
     * descriptions, {@code :dn} and matching rules stay. A bare item without outer parentheses ({@code uid=jdoe}) is
     * sanitised and returned bare. One pass with an explicit depth counter: linear time, no recursion.
     *
     * <p>Example: {@code (&(objectClass=person)(|(uid=jdoe)(cn=Jo*n*)))} gives
     * {@code (&(objectClass=?)(|(uid=?)(cn=?)))}.</p>
     *
     * @param filter filter text, may be null
     * @return the sanitised filter; null for null or a malformed filter (unbalanced parentheses, empty, a bad
     *         attribute description, a missing operator, an unescaped {@code (} in a value); never throws
     */
    public static String sanitize(String filter) {
        if (filter == null) {
            return null;
        }
        String s = filter.trim();
        int n = s.length();
        if (n == 0) {
            return null;
        }
        StringBuilder out = new StringBuilder(Math.min(n, 1024));
        if (s.charAt(0) != '(') {
            return item(s, 0, out, false) == n ? out.toString() : null;
        }
        int i = 0;
        int depth = 0;
        while (true) {
            if (i >= n || s.charAt(i) != '(') {
                return null;
            }
            out.append('(');
            i++;
            depth++;
            if (i >= n) {
                return null;
            }
            char c = s.charAt(i);
            if (c == '&' || c == '|' || c == '!') {
                out.append(c);
                i++;
            } else {
                i = item(s, i, out, true);
                if (i < 0) {
                    return null;
                }
            }
            while (i < n && s.charAt(i) == ')') {
                out.append(')');
                i++;
                depth--;
                if (depth == 0) {
                    return i == n ? out.toString() : null;
                }
            }
        }
    }

    /**
     * Parses one item ({@code attr op value}) from {@code start} and appends it sanitised.
     *
     * @param closed true inside parentheses: the value ends at the next unescaped {@code )}, which is not consumed;
     *               false for a bare item: the value runs to the end and a {@code )} is an error
     * @return the index after the value, or -1 when the item is malformed
     */
    private static int item(String s, int start, StringBuilder out, boolean closed) {
        int n = s.length();
        int i = start;
        while (i < n && isAttrChar(s.charAt(i))) {
            i++;
        }
        boolean hasAttr = i > start;
        out.append(s, start, i);
        if (i >= n) {
            return -1;
        }
        char c = s.charAt(i);
        boolean presenceAllowed = false;
        if (c == ':') {
            // extensible match: attr? (":" token)* ":="
            boolean hasRule = false;
            while (true) {
                if (i + 1 < n && s.charAt(i + 1) == '=') {
                    out.append(":=");
                    i += 2;
                    break;
                }
                int t = i + 1;
                while (t < n && isRuleChar(s.charAt(t))) {
                    t++;
                }
                if (t == i + 1 || t >= n || s.charAt(t) != ':') {
                    return -1;
                }
                if (!"dn".equalsIgnoreCase(s.substring(i + 1, t))) {
                    hasRule = true;
                }
                out.append(s, i, t);
                i = t;
            }
            if (!hasAttr && !hasRule) {
                return -1;
            }
        } else if (!hasAttr) {
            return -1;
        } else if (c == '=') {
            out.append('=');
            i++;
            presenceAllowed = true;
        } else if ((c == '~' || c == '>' || c == '<') && i + 1 < n && s.charAt(i + 1) == '=') {
            out.append(c).append('=');
            i += 2;
        } else {
            return -1;
        }
        int v = i;
        while (i < n) {
            char ch = s.charAt(i);
            if (ch == '\\') {
                if (i + 1 >= n) {
                    return -1;
                }
                i += 2;
            } else if (ch == ')') {
                if (!closed) {
                    return -1;
                }
                break;
            } else if (ch == '(') {
                return -1;
            } else {
                i++;
            }
        }
        if (closed && i >= n) {
            return -1;
        }
        out.append(presenceAllowed && i - v == 1 && s.charAt(v) == '*' ? "*" : "?");
        return i;
    }

    private static boolean isAttrChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
            || c == '-' || c == '.' || c == ';' || c == '_';
    }

    private static boolean isRuleChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '.';
    }
}
