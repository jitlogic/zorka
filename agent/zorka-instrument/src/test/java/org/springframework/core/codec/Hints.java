package org.springframework.core.codec;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Fake of spring-core's {@code Hints}: the maps its static methods make, as Spring makes them. */
public abstract class Hints {

    public static final String LOG_PREFIX_HINT = Hints.class.getName() + ".logPrefix";
    /** Hint name of the Reactor context the Jackson encoders merge in. */
    public static final String CONTEXT_VIEW = "reactor.util.context.ContextView";

    public static Map<String, Object> none() {
        return Collections.emptyMap();
    }

    public static Map<String, Object> from(String hintName, Object value) {
        return Collections.singletonMap(hintName, value);
    }

    public static Map<String, Object> merge(Map<String, Object> hints1, Map<String, Object> hints2) {
        if (hints1.isEmpty() && hints2.isEmpty()) {
            return Collections.emptyMap();
        } else if (hints2.isEmpty()) {
            return hints1;
        } else if (hints1.isEmpty()) {
            return hints2;
        }
        Map<String, Object> result = new HashMap<String, Object>(hints1.size() + hints2.size());
        result.putAll(hints1);
        result.putAll(hints2);
        return result;
    }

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
