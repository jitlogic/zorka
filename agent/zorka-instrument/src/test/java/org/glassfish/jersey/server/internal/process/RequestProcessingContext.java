package org.glassfish.jersey.server.internal.process;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/** Test stub under Jersey's name. */
public class RequestProcessingContext {

    private final Object request;
    private final boolean fail;

    public RequestProcessingContext(Object request, boolean fail) {
        this.request = request;
        this.fail = fail;
    }

    public Object request() {
        if (fail) {
            throw new InjectedFault("RequestProcessingContext.request");
        }
        return request;
    }
}
