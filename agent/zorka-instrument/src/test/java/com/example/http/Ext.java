package com.example.http;

/** What a servlet body calls on {@link ExtCalls} (the instrumented class); not instrumented itself. */
public interface Ext {
    void attr(String value);

    void register(Object key);

    void keyed(Object key, String value);

    void route(String template);
}
