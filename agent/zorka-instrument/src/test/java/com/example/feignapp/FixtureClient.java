package com.example.feignapp;

import com.example.http.Wire;
import feign.Client;
import feign.Request;
import feign.Response;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Instrumented fixture: a Feign client that calls the wire client {@code calls} times, each with a fresh header map
 * (holding {@code traceparent} when given), and then answers.
 */
public class FixtureClient implements Client {

    private final Wire wire;
    private final int calls;
    private final String traceparent;
    private final Answer answer;

    public FixtureClient(Wire wire, int calls, String traceparent, Answer answer) {
        this.wire = wire;
        this.calls = calls;
        this.traceparent = traceparent;
        this.answer = answer;
    }

    @Override
    public Response execute(Request request, Request.Options options) throws IOException {
        for (int i = 0; i < calls; i++) {
            Map<String, String> headers = new HashMap<String, String>();
            if (traceparent != null) {
                headers.put("traceparent", traceparent);
            }
            wire.send(headers, request.url());
        }
        return answer.get();
    }
}
