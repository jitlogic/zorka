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

/**
 * {@code db.operation.name} of a statement text: its first keyword (SQL, CQL, Cypher, SQL++) as an upper-case constant
 * of a fixed list, else {@link #OTHER}. Skips leading whitespace, {@code (} and comments; JDBC escapes
 * {@code {call ...}} and {@code {? = call ...}} give {@code CALL}; prefix words ({@code OPTIONAL MATCH},
 * {@code DETACH DELETE}, {@code BEGIN [UNLOGGED|COUNTER] BATCH}) and {@code WITH [RECURSIVE]} (the first listed
 * keyword at parenthesis depth 0 after it, quoted text and comments skipped) are resolved. Reads at most the first
 * {@value #MAX_CHARS} characters, in one linear pass with no regex and no allocation: results are constants.
 */
public final class DbOperations {

    /** The most characters read of a statement. */
    public static final int MAX_CHARS = 4096;

    /** Anything not on the list (also null or blank text). */
    public static final String OTHER = "other";
    public static final String CALL = "CALL";
    public static final String COMMIT = "COMMIT";
    public static final String ROLLBACK = "ROLLBACK";
    public static final String BATCH = "BATCH";

    private static final String[] OPS = {
        "SELECT", "INSERT", "UPDATE", "DELETE", "MERGE", "UPSERT", "REPLACE", CALL, "EXEC", "EXECUTE", "VALUES",
        "CREATE", "ALTER", "DROP", "TRUNCATE", "RENAME", "COMMENT", "GRANT", "REVOKE", "BEGIN", "START", COMMIT,
        ROLLBACK, "SAVEPOINT", "RELEASE", "SET", "SHOW", "USE", "LOCK", "EXPLAIN", "DESCRIBE", "ANALYZE", "VACUUM",
        "COPY", "PRAGMA", "PREPARE", BATCH, "MATCH", "RETURN", "UNWIND", "FOREACH", "LOAD", "INFER", "ADVISE",
        "BUILD",
    };

    /** {@code BATCH <op>} of each entry of {@link #OPS}. */
    private static final String[] BATCH_OPS = new String[OPS.length];

    static {
        for (int i = 0; i < OPS.length; i++) {
            BATCH_OPS[i] = BATCH + " " + OPS[i];
        }
    }

    private DbOperations() {
    }

    /** @return {@code BATCH <op>} for an operation of the list, {@link #BATCH} for null (a mixed batch) or another */
    public static String batch(String op) {
        if (op != null) {
            for (int i = 0; i < OPS.length; i++) {
                if (OPS[i].equals(op)) {
                    return OPS[i] == BATCH ? BATCH : BATCH_OPS[i];
                }
            }
        }
        return BATCH;
    }

    /** @return the operation of a statement text: a constant of the list or {@link #OTHER}; never throws */
    public static String of(String text) {
        if (text == null) {
            return OTHER;
        }
        int end = Math.min(text.length(), MAX_CHARS);
        int i = skip(text, 0, end, true);
        if (i >= end) {
            return OTHER;
        }
        if (text.charAt(i) == '{') {
            return escape(text, i + 1, end);
        }
        int e = wordEnd(text, i, end);
        if (e == i || !Character.isLetter(text.charAt(i)) || !whole(text, e, end)) {
            return OTHER;
        }
        if (is(text, i, e, "OPTIONAL")) {
            return next(text, e, end, "MATCH");
        } else if (is(text, i, e, "DETACH")) {
            return next(text, e, end, "DELETE");
        } else if (is(text, i, e, "WITH")) {
            return with(text, e, end);
        }
        String op = lookup(text, i, e);
        if (op == null) {
            return OTHER;
        }
        if (op.equals("BEGIN")) {
            int j = skip(text, e, end, false);
            int je = wordEnd(text, j, end);
            if (is(text, j, je, "UNLOGGED") || is(text, j, je, "COUNTER")) {
                j = skip(text, je, end, false);
                je = wordEnd(text, j, end);
            }
            return is(text, j, je, BATCH) ? BATCH : op;
        }
        return op;
    }

    /** {@code {call ...}} or {@code {? = call ...}}: after the brace. */
    private static String escape(String text, int i, int end) {
        i = skip(text, i, end, false);
        if (i < end && text.charAt(i) == '?') {
            i = skip(text, i + 1, end, false);
            if (i >= end || text.charAt(i) != '=') {
                return OTHER;
            }
            i = skip(text, i + 1, end, false);
        }
        return is(text, i, wordEnd(text, i, end), CALL) ? CALL : OTHER;
    }

    /** @return {@code op} when the next word is {@code op}, else {@link #OTHER} */
    private static String next(String text, int i, int end, String op) {
        int j = skip(text, i, end, false);
        return is(text, j, wordEnd(text, j, end), op) ? lookup(text, j, j + op.length()) : OTHER;
    }

    /**
     * {@code WITH [RECURSIVE] ...}: the first listed keyword at parenthesis depth 0, other than a name (the word after
     * {@code WITH}, {@code RECURSIVE} or a depth-0 comma) or a property (a word directly after a dot).
     */
    private static String with(String text, int i, int end) {
        int depth = 0;
        boolean name = true;
        while (i < end) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
                name = false;
                i++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
                name = false;
                i++;
            } else if (c == '\'' || c == '"' || c == '`') {
                int q = indexOf(text, c, i + 1, end);
                if (q < 0) {
                    return OTHER;
                }
                name = false;
                i = q + 1;
            } else if (comment(text, i, end)) {
                i = skipComment(text, i, end);
            } else if (wordChar(c)) {
                int e = wordEnd(text, i, end);
                boolean skipped = name || text.charAt(i - 1) == '.';
                name = name && is(text, i, e, "RECURSIVE");
                if (!skipped && depth == 0 && Character.isLetter(c) && whole(text, e, end)) {
                    String op = keyword(text, i, e, end);
                    if (op != null) {
                        return op;
                    }
                }
                i = e;
            } else {
                if (!Character.isWhitespace(c)) {
                    name = c == ',' && depth == 0;
                }
                i++;
            }
        }
        return OTHER;
    }

    /** @return the operation a word at depth 0 after WITH starts (prefix words resolved), or null */
    private static String keyword(String text, int i, int e, int end) {
        if (is(text, i, e, "OPTIONAL")) {
            String op = next(text, e, end, "MATCH");
            return op == OTHER ? null : op;
        } else if (is(text, i, e, "DETACH")) {
            String op = next(text, e, end, "DELETE");
            return op == OTHER ? null : op;
        } else if (is(text, i, e, "RECURSIVE")) {
            return null;
        }
        return lookup(text, i, e);
    }

    private static String lookup(String text, int i, int e) {
        for (String op : OPS) {
            if (is(text, i, e, op)) {
                return op;
            }
        }
        return null;
    }

    private static boolean is(String text, int i, int e, String word) {
        return e - i == word.length() && text.regionMatches(true, i, word, 0, word.length());
    }

    private static boolean wordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '$'
                || c > 127 && Character.isLetterOrDigit(c);
    }

    private static int wordEnd(String text, int i, int end) {
        while (i < end && wordChar(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean comment(String text, int i, int end) {
        if (i + 1 >= end) {
            return false;
        }
        char c = text.charAt(i), d = text.charAt(i + 1);
        return c == '/' && d == '*' || c == '-' && d == '-';
    }

    /** @return the index after a comment that starts at {@code i}, or {@code end} when it does not end in time */
    private static int skipComment(String text, int i, int end) {
        if (text.charAt(i) == '/') {
            for (int j = i + 2; j + 1 < end; j++) {
                if (text.charAt(j) == '*' && text.charAt(j + 1) == '/') {
                    return j + 2;
                }
            }
            return end;
        }
        int nl = indexOf(text, '\n', i + 2, end);
        return nl < 0 ? end : nl + 1;
    }

    /** @return the index of {@code c} in {@code [i, end)}, or -1 */
    private static int indexOf(String text, char c, int i, int end) {
        for (int j = i; j < end; j++) {
            if (text.charAt(j) == c) {
                return j;
            }
        }
        return -1;
    }

    /** @return false when a word ending at {@code e} may go on past the bound (cut by it) */
    private static boolean whole(String text, int e, int end) {
        return e < end || end == text.length();
    }

    /** @return the index of the first character that is not whitespace, a comment or (when asked) {@code (} */
    private static int skip(String text, int i, int end, boolean parens) {
        while (i < end) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || parens && c == '(') {
                i++;
            } else if (comment(text, i, end)) {
                i = skipComment(text, i, end);
            } else {
                break;
            }
        }
        return i;
    }
}
