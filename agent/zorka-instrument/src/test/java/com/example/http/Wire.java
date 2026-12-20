package com.example.http;

import java.util.Map;

/** A wire client call; implemented by {@link WireClient}, not instrumented itself. */
public interface Wire {
    int send(Map<String, String> headers, String url);
}
