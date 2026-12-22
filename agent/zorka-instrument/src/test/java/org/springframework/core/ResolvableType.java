package org.springframework.core;

/** Fake of Spring's {@code ResolvableType}: a marker type of the codec signatures. */
public class ResolvableType {

    public static ResolvableType forClass(Class<?> c) {
        return new ResolvableType();
    }
}
