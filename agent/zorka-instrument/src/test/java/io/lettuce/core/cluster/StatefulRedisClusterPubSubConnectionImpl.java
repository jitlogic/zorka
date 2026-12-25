package io.lettuce.core.cluster;

import io.lettuce.core.StatefulRedisConnectionImpl;

/** A cluster's Pub/Sub connection: unlike its command connection, a stateful one, whose database stays 0. */
public class StatefulRedisClusterPubSubConnectionImpl extends StatefulRedisConnectionImpl {

    public StatefulRedisClusterPubSubConnectionImpl() {
        super(0);
    }
}
