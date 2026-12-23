package com.datastax.oss.driver.internal.core.metadata;

import com.datastax.oss.driver.api.core.metadata.EndPoint;
import java.net.InetSocketAddress;

/** Test stub named as the java-driver's end point behind an SNI proxy: it has no field {@code address}. */
public class SniEndPoint implements EndPoint {

    private final InetSocketAddress proxyAddress;

    public SniEndPoint(InetSocketAddress proxyAddress) {
        this.proxyAddress = proxyAddress;
    }

    @Override
    public InetSocketAddress resolve() {
        throw new AssertionError("resolve() called for " + proxyAddress);
    }
}
