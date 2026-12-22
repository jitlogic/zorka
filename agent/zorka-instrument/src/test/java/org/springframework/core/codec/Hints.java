package org.springframework.core.codec;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Test stub under Spring's name ({@code WEBFLUX_STREAM_HINTS} hooks the return of {@code merge(Map, String, Object)}):
 * as the real one, a new map of the given hints plus one entry; a singleton map for empty hints.
 */
public abstract class Hints {

    public static final String CONTEXT_VIEW = "reactor.util.context.ContextView";

    public static Map<String, Object> merge(Map<String, Object> hints, String hintName, Object hintValue) {
        if (hints.isEmpty()) {
            return Collections.singletonMap(hintName, hintValue);
        }
        Map<String, Object> result = new HashMap<String, Object>(hints.size() + 1);
        result.putAll(hints);
        result.put(hintName, hintValue);
        return result;
    }
}
