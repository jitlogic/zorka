package com.jitlogic.zorka.api;

import java.util.Map;

/**
 * An annotation as it is in the class file. Immutable; the annotation type is not loaded.
 *
 * @since 1.2
 */
public interface AnnotationData {

    /** @return class name of the annotation type, with dots ({@code $} before a nested class) */
    String type();

    /**
     * Values by member name. Only members the class file has: one left at its default is missing. Primitive values are
     * boxed; an enum constant is its name and a class is its class name, both {@code String}; a nested annotation is
     * an {@code AnnotationData}; an array of any of these is a {@code List}.
     */
    Map<String, Object> values();
}
