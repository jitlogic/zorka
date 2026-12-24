package com.jitlogic.zorka.api;

import java.util.List;

/**
 * A method of a class being loaded, as its class file describes it. Annotations are those of the package the
 * {@link AnnotationHandler} is registered for, of runtime and class retention. Immutable; no class is loaded for it.
 *
 * @since 1.2
 */
public interface AnnotatedMethod {

    /** @return class name with dots ({@code $} before a nested class) */
    String className();

    String methodName();

    /** @return method descriptor as in the class file, for example {@code (Ljava/lang/String;J)V} */
    String descriptor();

    /** @return access flags as in the class file ({@code 0x0008}: static) */
    int access();

    /** @return annotations of the class itself, not of its superclasses */
    List<AnnotationData> classAnnotations();

    /** @return annotations of the method */
    List<AnnotationData> annotations();

    /**
     * @param parameter position in the {@link #descriptor()}, from 0; the argument index of {@link Spy#fetchArg} is the
     *                  same for a static method and one more for an instance method
     */
    List<AnnotationData> parameterAnnotations(int parameter);

    /**
     * @param parameter position in the {@link #descriptor()}, from 0
     * @return name of the parameter, or null when the class file has none (compiled without {@code -parameters} and
     * without {@code -g})
     */
    String parameterName(int parameter);
}
