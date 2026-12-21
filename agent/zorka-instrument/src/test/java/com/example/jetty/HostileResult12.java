package com.example.jetty;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.client.Result;

/** A Jetty 12 result whose getters (read only by the agent) throw. */
public class HostileResult12 extends Result {

    public HostileResult12() {
        super(null, null, null);
    }

    @Override
    public Request getRequest() {
        throw new InjectedFault("HostileResult12.getRequest");
    }

    @Override
    public Response getResponse() {
        throw new InjectedFault("HostileResult12.getResponse");
    }

    @Override
    public Throwable getFailure() {
        throw new InjectedFault("HostileResult12.getFailure");
    }
}
