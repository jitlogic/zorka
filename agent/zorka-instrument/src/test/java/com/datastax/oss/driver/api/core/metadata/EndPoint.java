package com.datastax.oss.driver.api.core.metadata;

import java.net.SocketAddress;

/** Test stub named as the Cassandra java-driver's node address. */
public interface EndPoint {
    /** May look a name up in DNS: the agent must not call it. */
    SocketAddress resolve();
}
