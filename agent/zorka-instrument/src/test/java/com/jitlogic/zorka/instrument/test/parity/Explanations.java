package com.jitlogic.zorka.instrument.test.parity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Parsed {@code parity/<module id>.txt}: config props and the explained diff lines.
 *
 * <pre>
 * # comment
 * prop http.params = yes
 * - &lt;exact BSH-only line&gt;
 * + &lt;exact Module-only line&gt;
 * = &lt;explanation of the group above&gt;
 * </pre>
 */
public final class Explanations {

    private static final String AUTO = "auto.";

    private final Map<String, String> props;
    private final Set<String> lines;

    private Explanations(Map<String, String> props, Set<String> lines) {
        this.props = Collections.unmodifiableMap(props);
        this.lines = Collections.unmodifiableSet(lines);
    }

    /** @return no props, no lines (a Module without a file) */
    public static Explanations empty() {
        return new Explanations(new LinkedHashMap<String, String>(), new LinkedHashSet<String>());
    }

    /**
     * @param id   Module id, for messages
     * @param text file content
     * @return parsed explanations
     * @throws IllegalArgumentException {@code parity/<id>.txt:<line>: <reason>} on a format error
     */
    public static Explanations parse(String id, String text) {
        Map<String, String> props = new LinkedHashMap<String, String>();
        Set<String> lines = new LinkedHashSet<String>();
        Set<String> group = new LinkedHashSet<String>();
        int groupStart = 0;
        int no = 0;
        for (String raw : text.split("\n", -1)) {
            no++;
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (line.startsWith("- ") || line.startsWith("+ ")) {
                if (group.isEmpty()) {
                    groupStart = no;
                }
                group.add(line);
            } else if (trimmed.equals("=") || line.startsWith("= ")) {
                String why = trimmed.substring(1).trim();
                if (group.isEmpty()) {
                    throw error(id, no, "'=' without '-' or '+' lines before it");
                }
                if (why.isEmpty()) {
                    throw error(id, no, "empty explanation");
                }
                lines.addAll(group);
                group.clear();
            } else if (line.startsWith("prop ")) {
                if (!group.isEmpty()) {
                    throw error(id, no, "'prop' inside a group of lines without '=' (group starts at line "
                        + groupStart + ")");
                }
                String body = line.substring(5);
                int eq = body.indexOf('=');
                if (eq < 0 || body.substring(0, eq).trim().isEmpty()) {
                    throw error(id, no, "expected 'prop <key> = <value>'");
                }
                props.put(body.substring(0, eq).trim(), body.substring(eq + 1).trim());
            } else {
                throw error(id, no, "unknown line (expected '#', 'prop ', '- ', '+ ' or '= '): " + line);
            }
        }
        if (!group.isEmpty()) {
            throw error(id, groupStart, "group of lines without a closing '=' explanation");
        }
        return new Explanations(props, lines);
    }

    private static IllegalArgumentException error(String id, int line, String reason) {
        return new IllegalArgumentException("parity/" + id + ".txt:" + line + ": " + reason);
    }

    /** @return all {@code prop} lines, in file order */
    public Map<String, String> props() {
        return props;
    }

    /** @return props applied to both sides (not {@code auto.*}) */
    public Map<String, String> sharedProps() {
        return filter(false);
    }

    /** @return props applied to the BSH side only ({@code auto.*}) */
    public Map<String, String> bshOnlyProps() {
        return filter(true);
    }

    /** @return the explained lines, each as in the diff ({@code - …} or {@code + …}) */
    public Set<String> lines() {
        return lines;
    }

    private Map<String, String> filter(boolean auto) {
        Map<String, String> ret = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : props.entrySet()) {
            if (e.getKey().startsWith(AUTO) == auto) {
                ret.put(e.getKey(), e.getValue());
            }
        }
        return ret;
    }
}
