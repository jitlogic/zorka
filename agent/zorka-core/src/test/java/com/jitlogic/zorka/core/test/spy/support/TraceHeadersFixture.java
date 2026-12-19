package com.jitlogic.zorka.core.test.spy.support;

import java.util.Map;

/**
 * Instrumented by the trace header tests: {@code call} stands for a client call; a Probe fetches the carrier
 * (argument 1) and runs {@code injectContext} on it.
 */
public class TraceHeadersFixture {

    public void call(Map<String, String> carrier) {
        carrier.size(); // the body of the client call
    }
}
