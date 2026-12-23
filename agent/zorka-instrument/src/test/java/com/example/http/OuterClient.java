package com.example.http;

import java.util.HashMap;
import java.util.Map;

/**
 * Instrumented fixture: outer client begin points (hooked with {@code CLIENT_GUARD}) calling a wire client
 * {@code times} times, each with a fresh wire carrier.
 */
public class OuterClient implements Outer {

    private final Wire wire;

    public OuterClient(Wire wire) {
        this.wire = wire;
    }

    @Override
    public int execute(Map<String, String> headers, String url, int times) {
        int status = 0;
        for (int i = 0; i < times; i++) {
            status = wire.send(new HashMap<String, String>(), url);
        }
        return status;
    }

    @Override
    public int executeNested(Map<String, String> headers, String url, int times) {
        return execute(headers, url, times);
    }

    @Override
    public int executeNoHeaders(String url, int times, String appTraceparent) {
        int status = 0;
        for (int i = 0; i < times; i++) {
            Map<String, String> m = new HashMap<String, String>();
            if (appTraceparent != null) {
                m.put("traceparent", appTraceparent);
            }
            status = wire.send(m, url);
        }
        return status;
    }

    @Override
    public int executeBare(Map<String, String> headers, String... urls) {
        int status = 0;
        for (String url : urls) {
            status = wire.send(headers != null ? headers : new HashMap<String, String>(), url);
        }
        return status;
    }
}
