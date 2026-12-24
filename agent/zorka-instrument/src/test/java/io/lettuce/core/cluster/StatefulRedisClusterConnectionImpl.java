package io.lettuce.core.cluster;

import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.protocol.RedisCommand;

import java.util.Collection;

/** A second subclass: no {@code state}, and no connect through {@code RedisClient}. */
public class StatefulRedisClusterConnectionImpl extends RedisChannelHandler {

    @Override
    public RedisCommand dispatch(RedisCommand command) {
        return super.dispatch(command);
    }

    @Override
    public Collection<RedisCommand> dispatch(Collection<? extends RedisCommand> commands) {
        return super.dispatch(commands);
    }
}
