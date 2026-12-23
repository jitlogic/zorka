package com.example.http;

/** A wire client whose requests end later or elsewhere; see {@link KeyedCalls}. */
public interface Keyed {

    void begin(Object key, String url, Object carrier);

    void status(Object key, Object status);

    void end(Object key, Object status, Throwable ex);
}
