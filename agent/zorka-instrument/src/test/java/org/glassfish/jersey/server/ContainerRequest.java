package org.glassfish.jersey.server;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/** Test stub under Jersey's name; the getters return whatever the test gives, or throw. */
public class ContainerRequest {

    private final Object baseUri;
    private final Object uriInfo;
    private final boolean fail;

    public ContainerRequest(Object baseUri, Object uriInfo, boolean fail) {
        this.baseUri = baseUri;
        this.uriInfo = uriInfo;
        this.fail = fail;
    }

    public Object getBaseUri() {
        if (fail) {
            throw new InjectedFault("ContainerRequest.getBaseUri");
        }
        return baseUri;
    }

    public Object getUriInfo() {
        if (fail) {
            throw new InjectedFault("ContainerRequest.getUriInfo");
        }
        return uriInfo;
    }
}
