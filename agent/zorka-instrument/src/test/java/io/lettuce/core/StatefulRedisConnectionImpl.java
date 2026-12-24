package io.lettuce.core;

import io.lettuce.core.protocol.RedisCommand;

import java.util.Collection;

public class StatefulRedisConnectionImpl extends RedisChannelHandler {

    private final ConnectionState state;

    public StatefulRedisConnectionImpl(int db) {
        this.state = new ConnectionState(db);
    }

    @Override
    public RedisCommand dispatch(RedisCommand command) {
        return super.dispatch(command);
    }

    @Override
    public Collection<RedisCommand> dispatch(Collection<? extends RedisCommand> commands) {
        return super.dispatch(commands);
    }
}
