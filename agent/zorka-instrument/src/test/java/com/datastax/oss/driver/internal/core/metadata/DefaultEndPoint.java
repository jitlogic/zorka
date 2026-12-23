package com.datastax.oss.driver.internal.core.metadata;

import com.datastax.oss.driver.api.core.metadata.EndPoint;
import java.net.InetSocketAddress;

/** Test stub named as the java-driver's end point of a plain address. */
public class DefaultEndPoint implements EndPoint {

    private final InetSocketAddress address;

    public DefaultEndPoint(InetSocketAddress address) {
        this.address = address;
    }

    @Override
    public InetSocketAddress resolve() {
        throw new AssertionError("resolve() called");
    }
}
