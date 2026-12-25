package com.example.redisapp;

import io.lettuce.core.output.CommandOutput;
import io.lettuce.core.protocol.Command;
import io.lettuce.core.protocol.CommandType;
import io.lettuce.core.protocol.CommandWrapper;
import io.lettuce.core.protocol.ProtocolKeyword;
import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.CommandObject;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisSocketFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.commands.ProtocolCommand;

/** Client objects whose members throw. */
public final class HostileScenarios {

    private HostileScenarios() {
    }

    /** A Lettuce command that cannot say its type, and whose output cannot be had once {@code complete} ran. */
    public static Object command() {
        return new CommandWrapper(new Command(CommandType.GET)) {
            @Override
            public ProtocolKeyword getType() {
                throw new IllegalStateException("type");
            }

            @Override
            public CommandOutput getOutput() {
                throw new IllegalStateException("output");
            }

            @Override
            public boolean isDone() {
                throw new IllegalStateException("done");
            }
        };
    }

    /** A Jedis command whose bytes cannot be had, on a connection with no address. */
    public static Object execute() {
        ProtocolCommand command = () -> {
            throw new IllegalStateException("raw");
        };
        Jedis jedis = new Jedis(new Connection(new DefaultJedisSocketFactory(null)));
        return jedis.getConnection().executeCommand(new CommandObject<Object>(new CommandArguments(command)));
    }
}
