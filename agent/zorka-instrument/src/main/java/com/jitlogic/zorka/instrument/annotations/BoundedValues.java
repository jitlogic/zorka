package com.jitlogic.zorka.instrument.annotations;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the first distinct values of a label and turns all later ones into {@code _OTHER}, so that a label with values
 * from the application can't make a metric grow without end. Thread-safe; a known value costs one lookup.
 */
final class BoundedValues {

    private final int max;
    private final ConcurrentHashMap<String, Boolean> kept = new ConcurrentHashMap<String, Boolean>();
    private volatile boolean full;

    BoundedValues(int max) {
        this.max = max;
        this.full = max <= 0;
    }

    /** @return the value, or {@code _OTHER} when it came too late */
    String limit(String value) {
        boolean complete = full; // before the lookup: afterwards the last place may have gone to this value
        return kept.containsKey(value) || !complete && add(value) ? value : FailureRules.OTHER;
    }

    private synchronized boolean add(String value) {
        if (value.equals(FailureRules.OTHER)) {
            return true; // takes no place
        }
        if (kept.size() >= max) {
            return kept.containsKey(value); // another thread may have been faster
        }
        kept.put(value, Boolean.TRUE);
        full = kept.size() >= max;
        return true;
    }
}
