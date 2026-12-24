package com.jitlogic.zorka.api;

import java.util.List;

/**
 * Decides how annotated methods are instrumented; registered with {@link Spy#onAnnotations}.
 *
 * @since 1.2
 */
public interface AnnotationHandler {

    /**
     * Called once per method with a body, while its class is loaded, so on any thread and on several at once. All such
     * methods of the class are passed, also those without an annotation; constructors, static initialisers and methods
     * the compiler generated (bridge, synthetic) are not. An exception is logged and leaves the whole class to the
     * other spy definitions.
     *
     * @return definitions for exactly this method, without matchers; an empty list (or null) leaves it alone
     */
    List<SpyDefinition> instrument(AnnotatedMethod method);
}
