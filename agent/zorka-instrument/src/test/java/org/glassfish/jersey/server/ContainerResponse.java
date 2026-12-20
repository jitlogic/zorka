package org.glassfish.jersey.server;

/** Test stub under Jersey's name. */
public class ContainerResponse {

    private final int status;

    public ContainerResponse(int status) {
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
