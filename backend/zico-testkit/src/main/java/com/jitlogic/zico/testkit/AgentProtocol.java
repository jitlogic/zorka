package com.jitlogic.zico.testkit;

/** Endpoints, content type and header names of the agent submission protocol (agent 2.0.3). */
public final class AgentProtocol {

    public static final String SUBMIT_AGD = "/agent/submit/agd";
    public static final String SUBMIT_TRC = "/agent/submit/trc";
    public static final String CONTENT_TYPE = "application/zorka+cbor+v1";
    public static final String SESSION_ID = "X-Zorka-Session-ID";
    public static final String SESSION_RESET = "X-Zorka-Session-Reset";
    public static final String TRACE_ID = "X-Zorka-Trace-ID";

    private AgentProtocol() {
    }
}
