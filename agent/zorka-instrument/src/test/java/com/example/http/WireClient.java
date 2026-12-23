package com.example.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Instrumented fixture: a wire client (hooked with {@code WIRE_GUARD}) answering the given statuses in turn; a
 * negative one is a connection lost without a response (it throws).
 */
public class WireClient implements Wire {

    private final int[] statuses;
    private int next;
    private final List<Map<String, String>> sent = Collections.synchronizedList(new ArrayList<Map<String, String>>());

    public WireClient(int[] statuses) {
        this.statuses = statuses;
    }

    @Override
    public int send(Map<String, String> headers, String url) {
        sent.add(headers);
        int s = statuses[Math.min(next, statuses.length - 1)];
        next++;
        if (s < 0) {
            throw new IllegalStateException("connection reset");
        }
        return s;
    }

    public List<Map<String, String>> sent() {
        return sent;
    }
}
