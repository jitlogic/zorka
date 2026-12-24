package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.ModuleLog;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The warnings about annotations: one log line per declaration, also when several class loaders load the class or two
 * threads transform it at once. Only texts are kept, no class or loader.
 */
final class Warnings {

    /** Most texts remembered; warnings past it are logged each time. */
    private static final int REMEMBERED = 1000;

    private final ModuleLog log;
    private final Set<String> logged = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    Warnings(ModuleLog log) {
        this.log = log;
    }

    /**
     * @param annotation the annotation as in the source
     * @param place      parameter, class and method
     */
    void skipped(String annotation, String place, String reason) {
        String text = "Annotation " + annotation + " of " + place + " is skipped: " + reason;
        if (logged.contains(text) || logged.size() < REMEMBERED && !logged.add(text)) {
            return;
        }
        log.warn("{}", text);
    }
}
