package io.lettuce.core.masterreplica;

import io.lettuce.core.StatefulRedisConnectionImpl;

/** The connection of {@code MasterReplica}, in front of its node connections. */
public class StatefulRedisMasterReplicaConnectionImpl extends StatefulRedisConnectionImpl {

    public StatefulRedisMasterReplicaConnectionImpl(int db) {
        super(db);
    }
}
