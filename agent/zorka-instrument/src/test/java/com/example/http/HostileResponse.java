package com.example.http;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/** A servlet response whose {@code getStatus} and {@code getHeader} throw. */
public class HostileResponse extends TestResponse {

    public HostileResponse() {
        super(200);
    }

    @Override
    public int getStatus() {
        throw new InjectedFault("HostileResponse.getStatus");
    }

    @Override
    public String getHeader(String name) {
        throw new InjectedFault("HostileResponse.getHeader");
    }
}
