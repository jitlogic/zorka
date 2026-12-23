package com.example.http;

import java.util.Map;

/** Outer client begin points of {@link OuterClient}; not instrumented itself. */
public interface Outer {
    int execute(Map<String, String> headers, String url, int times);

    int executeNested(Map<String, String> headers, String url, int times);

    int executeNoHeaders(String url, int times, String appTraceparent);

    /** One wire call per URL, each with {@code headers} (null: a fresh carrier); the begin point knows no URL. */
    int executeBare(Map<String, String> headers, String... urls);
}
