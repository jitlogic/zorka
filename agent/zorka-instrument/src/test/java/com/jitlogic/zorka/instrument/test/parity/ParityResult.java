package com.jitlogic.zorka.instrument.test.parity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Outcome of the parity run of one Module id. */
public final class ParityResult {

    private final String id;
    private final List<String> failures = new ArrayList<String>();
    private final List<String> diff = new ArrayList<String>();
    private final List<String> unexplained = new ArrayList<String>();
    private final List<String> stale = new ArrayList<String>();

    ParityResult(String id) {
        this.id = id;
    }

    ParityResult failure(String text) {
        failures.add(text);
        return this;
    }

    void diff(List<String> diff, List<String> unexplained, List<String> stale) {
        this.diff.addAll(diff);
        this.unexplained.addAll(unexplained);
        this.stale.addAll(stale);
    }

    public String id() {
        return id;
    }

    /** @return what stopped or failed the run: a format error, a missing script, a config error, ... */
    public List<String> failures() {
        return Collections.unmodifiableList(failures);
    }

    /** @return the whole difference ({@code - …} then {@code + …}), explained or not */
    public List<String> diff() {
        return Collections.unmodifiableList(diff);
    }

    /** @return difference lines that no explanation covers */
    public List<String> unexplained() {
        return Collections.unmodifiableList(unexplained);
    }

    /** @return lines of the Module's own explanation file that do not occur in the difference */
    public List<String> stale() {
        return Collections.unmodifiableList(stale);
    }

    /** @return no failure, no unexplained line, no stale line */
    public boolean ok() {
        return failures.isEmpty() && unexplained.isEmpty() && stale.isEmpty();
    }

    /** @return what is wrong, with the unexplained lines in explanation file syntax; empty when {@link #ok()} */
    public String message() {
        if (ok()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("parity of ").append(id).append(":\n");
        for (String f : failures) {
            sb.append("  failure: ").append(f).append('\n');
        }
        if (!unexplained.isEmpty()) {
            sb.append("  unexplained differences (review, then add to parity/").append(id)
                .append(".txt with an explanation after '='):\n");
            for (String l : unexplained) {
                sb.append(l).append('\n');
            }
            sb.append("= \n");
        }
        if (!stale.isEmpty()) {
            sb.append("  stale (in parity/").append(id).append(".txt but not in the difference):\n");
            for (String l : stale) {
                sb.append(l).append('\n');
            }
        }
        return sb.toString();
    }
}
