package org.springframework.ai;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Not a Spring AI class: base of the fixtures under Spring AI's names whose getters return prompt, reply or embedding
 * content. The agent must never call them, so each of them (and {@code toString()}) throws and is counted.
 */
public abstract class Guarded {

    /** Calls of a content getter or of {@code toString()} since the last reset. */
    public static final AtomicInteger TOUCHED = new AtomicInteger();

    public static RuntimeException content(String what) {
        TOUCHED.incrementAndGet();
        return new IllegalStateException("content read: " + what);
    }

    @Override
    public String toString() {
        throw content(getClass().getSimpleName() + ".toString");
    }
}
