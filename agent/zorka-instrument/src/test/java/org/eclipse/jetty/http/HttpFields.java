package org.eclipse.jetty.http;

/** Test stand-in for Jetty's {@code HttpFields} and {@code HttpFields.Mutable} (the members the agent uses). */
public interface HttpFields {

    String get(String name);

    /** {@code HttpFields.Mutable}: {@code put} overloads by name (a value, a number). */
    interface Mutable extends HttpFields {
        Mutable put(String name, String value);

        Mutable put(String name, long value);
    }
}
