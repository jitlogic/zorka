package io.lettuce.core;

import io.lettuce.core.protocol.Endpoint;

import java.util.function.Supplier;

public class RedisClient {

    public StatefulRedisConnectionImpl connect(RedisURI uri, int db) {
        StatefulRedisConnectionImpl connection = new StatefulRedisConnectionImpl(db);
        connectStatefulAsync(connection, null, uri, null);
        return connection;
    }

    /** As {@link #connect}, through the five-argument form of 7.x. */
    public StatefulRedisConnectionImpl connect7(RedisURI uri, int db) {
        StatefulRedisConnectionImpl connection = new StatefulRedisConnectionImpl(db);
        connectStatefulAsync(connection, null, uri, null, Boolean.FALSE);
        return connection;
    }

    private <S> Object connectStatefulAsync(StatefulRedisConnectionImpl connection, Endpoint endpoint, RedisURI uri,
                                            Supplier<Object> handler) {
        return null;
    }

    private <S> Object connectStatefulAsync(StatefulRedisConnectionImpl connection, Endpoint endpoint, RedisURI uri,
                                            Supplier<Object> handler, Boolean push) {
        return null;
    }
}
