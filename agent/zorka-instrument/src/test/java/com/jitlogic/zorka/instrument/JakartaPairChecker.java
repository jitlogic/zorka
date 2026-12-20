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
package com.jitlogic.zorka.instrument;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Checks, over a directory of Module golden files, that every {@code javax} dependency of a Module has its
 * {@code jakarta} counterpart (ADR "One Module serves both javax and jakarta").
 *
 * <p>The id of a Module is its golden file's path below the root, without {@code .txt}. Its <i>own lines</i> are its
 * {@code sdef <Probe> match ...} lines (compared from {@code match} on, so the Probe name may differ) and its
 * {@code trigger ...} lines, minus the lines of the golden file of every Module its {@code requires}
 * lines name (golden files list {@code requires} transitively); a required Module without a golden file, such as
 * {@code tracer}, contributes nothing. An own line that names a Jakarta namespace as {@code javax.<ns>} or
 * {@code javax/<ns>} needs an own line equal to it with those names turned to {@code jakarta}.</p>
 *
 * <p>Modules in the exemptions map (id to "family Epic ID: reason") may have unpaired lines; an exemption of a
 * Module that has none is a failure of its own.</p>
 */
final class JakartaPairChecker {

    /** Namespaces that exist under both {@code javax} and {@code jakarta}. */
    static final List<String> NAMESPACES = Arrays.asList(
        "activation", "annotation", "batch", "decorator", "ejb", "el", "enterprise", "faces", "inject",
        "interceptor", "jms", "json", "jws", "mail", "persistence", "resource", "security.auth.message",
        "security.enterprise", "security.jacc", "servlet", "transaction", "validation", "websocket", "ws.rs",
        "xml.bind", "xml.soap", "xml.ws");

    /** Sub-namespaces of {@link #NAMESPACES} that are JDK-only. */
    private static final List<String> JDK_ONLY = Arrays.asList("annotation.processing", "transaction.xa");

    private static final List<String> BY_LENGTH = byLength(NAMESPACES);
    private static final List<String> JDK_BY_LENGTH = byLength(JDK_ONLY);

    private JakartaPairChecker() {
    }

    private static List<String> byLength(List<String> names) {
        List<String> ret = new ArrayList<String>(names);
        ret.sort(Comparator.comparingInt(String::length).reversed());
        return ret;
    }

    /**
     * @param goldenRoot  directory of {@code <Module id>.txt} golden files
     * @param exemptions  Module id to the reason it may keep unpaired {@code javax} lines
     * @return the sorted failures: {@code <module>: <line>: no jakarta counterpart} and
     *         {@code <module>: stale exemption}
     */
    static List<String> check(File goldenRoot, Map<String, String> exemptions) throws IOException {
        Map<String, List<String>> files = read(goldenRoot);
        Set<String> failures = new TreeSet<String>();
        Set<String> exemptUsed = new HashSet<String>();

        for (Map.Entry<String, List<String>> e : files.entrySet()) {
            String module = e.getKey();
            List<String> own = ownLines(module, files);
            Set<String> ownSet = new HashSet<String>(own);
            for (String line : own) {
                String twin = toJakarta(line);
                if (twin.equals(line) || ownSet.contains(twin)) {
                    continue;
                }
                if (exemptions.containsKey(module)) {
                    exemptUsed.add(module);
                } else {
                    failures.add(module + ": " + line + ": no jakarta counterpart");
                }
            }
        }
        for (String module : exemptions.keySet()) {
            if (!exemptUsed.contains(module)) {
                failures.add(module + ": stale exemption");
            }
        }
        return new ArrayList<String>(failures);
    }

    /** @return the golden files by Module id, as the lines that count for the check ({@code requires}, sdef matches, triggers) */
    private static Map<String, List<String>> read(File root) throws IOException {
        Map<String, List<String>> ret = new TreeMap<String, List<String>>();
        Path base = root.toPath();
        List<Path> paths;
        try (Stream<Path> s = Files.walk(base)) {
            paths = s.filter(p -> p.toString().endsWith(".txt")).collect(Collectors.toList());
        }
        for (Path p : paths) {
            String id = base.relativize(p).toString().replace(File.separatorChar, '/');
            id = id.substring(0, id.length() - ".txt".length());
            List<String> lines = new ArrayList<String>();
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                if (line.startsWith("requires ") || line.startsWith("trigger ") || sdefMatch(line) != null) {
                    lines.add(line);
                }
            }
            ret.put(id, lines);
        }
        return ret;
    }

    /** @return the part of an {@code sdef <Probe> match ...} line from {@code match} on; null for any other line */
    private static String sdefMatch(String line) {
        if (!line.startsWith("sdef ")) {
            return null;
        }
        int sp = line.indexOf(' ', 5);
        return sp > 0 && line.startsWith("match ", sp + 1) ? line.substring(sp + 1) : null;
    }

    private static String normalized(String line) {
        String m = sdefMatch(line);
        return m != null ? m : line;
    }

    private static List<String> ownLines(String module, Map<String, List<String>> files) {
        Set<String> inherited = new HashSet<String>();
        for (String line : files.get(module)) {
            if (line.startsWith("requires ")) {
                List<String> req = files.get(line.substring("requires ".length()).trim());
                if (req != null) {
                    for (String r : req) {
                        if (!r.startsWith("requires ")) {
                            inherited.add(normalized(r));
                        }
                    }
                }
            }
        }
        List<String> own = new ArrayList<String>();
        for (String line : files.get(module)) {
            if (!line.startsWith("requires ") && !inherited.contains(normalized(line))) {
                own.add(normalized(line));
            }
        }
        return own;
    }

    /**
     * Turns every {@code javax.<ns>} and {@code javax/<ns>} of a Jakarta namespace into {@code jakarta}; the match is
     * on name segments ({@code javax.jmsx} is not {@code jms}), takes the longest namespace and leaves the
     * JDK-only {@code annotation.processing} and {@code transaction.xa}.
     */
    static String toJakarta(String text) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int hit = text.startsWith("javax", i) && startBoundary(text, i) ? namespaceAt(text, i + 6, i + 5) : -1;
            if (hit > 0) {
                sb.append("jakarta").append(text, i + 5, i + 5 + 1 + hit);
                i += 5 + 1 + hit;
            } else {
                sb.append(text.charAt(i));
                i++;
            }
        }
        return sb.toString();
    }

    /** @return length of the Jakarta namespace starting at {@code from} (after {@code javax.}), or -1 */
    private static int namespaceAt(String text, int from, int sepPos) {
        if (sepPos >= text.length() || (text.charAt(sepPos) != '.' && text.charAt(sepPos) != '/')) {
            return -1;
        }
        for (String jdk : JDK_BY_LENGTH) {
            if (nameAt(text, from, jdk)) {
                return -1;
            }
        }
        for (String ns : BY_LENGTH) {
            if (nameAt(text, from, ns)) {
                return ns.length();
            }
        }
        return -1;
    }

    /** @return true when the dotted name occurs at {@code from} ({@code .} or {@code /} in the text) and ends on a segment boundary */
    private static boolean nameAt(String text, int from, String name) {
        if (from + name.length() > text.length()) {
            return false;
        }
        for (int k = 0; k < name.length(); k++) {
            char c = text.charAt(from + k);
            char n = name.charAt(k);
            if (n == '.' ? c != '.' && c != '/' : c != n) {
                return false;
            }
        }
        int end = from + name.length();
        return end == text.length() || !Character.isJavaIdentifierPart(text.charAt(end));
    }

    /** {@code javax} starts a name: not inside a longer one, but after the {@code L} of a descriptor. */
    private static boolean startBoundary(String text, int i) {
        if (i == 0) {
            return true;
        }
        char p = text.charAt(i - 1);
        if (p == 'L') {
            return i == 1 || !Character.isJavaIdentifierPart(text.charAt(i - 2)) && text.charAt(i - 2) != '.';
        }
        return !Character.isJavaIdentifierPart(p) && p != '.' && p != '/';
    }
}
