package com.example.http;

import java.util.Map;

/** Outer client begin points of {@link OuterClient}; not instrumented itself. */
public interface Outer {
    int execute(Map<String, String> headers, String url, int times);

    int executeNested(Map<String, String> headers, String url, int times);

    int executeNoHeaders(String url, int times, String appTraceparent);
}
