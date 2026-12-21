package com.example.jetty;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.eclipse.jetty.client.api.Request;
import org.eclipse.jetty.client.api.Response;
import org.eclipse.jetty.client.api.Result;

/** A Jetty 11 result whose getters (read only by the agent) throw. */
public class HostileResult11 extends Result {

    public HostileResult11() {
        super(null, null, null);
    }

    @Override
    public Request getRequest() {
        throw new InjectedFault("HostileResult11.getRequest");
    }

    @Override
    public Response getResponse() {
        throw new InjectedFault("HostileResult11.getResponse");
    }

    @Override
    public Throwable getFailure() {
        throw new InjectedFault("HostileResult11.getFailure");
    }
}
