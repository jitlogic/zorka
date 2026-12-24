package com.example.redisapp;

import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.StatefulRedisConnectionImpl;
import io.lettuce.core.cluster.StatefulRedisClusterConnectionImpl;
import io.lettuce.core.protocol.AsyncCommand;
import io.lettuce.core.protocol.Command;
import io.lettuce.core.protocol.CommandType;
import io.lettuce.core.protocol.CommandWrapper;
import io.lettuce.core.protocol.ProtocolKeyword;
import io.lettuce.core.protocol.RedisCommand;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Commands through the Lettuce fakes; the tests reach them through {@code TransformingLoader.call} with JDK types
 * only.
 */
public final class LettuceScenarios {

    public static final String KEY = "secret-key-1";
    public static final String VALUE = "secret-value-1";

    private LettuceScenarios() {
    }

    public static Object connect(String host, int port, int db) {
        return new RedisClient().connect(new RedisURI(host, port), db);
    }

    public static Object connect7(String host, int port, int db) {
        return new RedisClient().connect7(new RedisURI(host, port), db);
    }

    public static Object cluster() {
        return new StatefulRedisClusterConnectionImpl();
    }

    public static void tracing(Object connection) {
        ((RedisChannelHandler) connection).tracing = true;
    }

    /** The reply arrives inside {@code write}. */
    public static void replyInsideWrite(Object connection) {
        ((RedisChannelHandler) connection).onWrite = RedisCommand::complete;
    }

    public static void failWrite(Object connection, RuntimeException failure) {
        ((RedisChannelHandler) connection).onWrite = c -> {
            throw failure;
        };
    }

    /** An API-level command of the sync and async APIs; a keyword off the enum inherits {@code name()}. */
    public static Object command(String keyword) {
        ProtocolKeyword type;
        try {
            type = CommandType.valueOf(keyword);
        } catch (IllegalArgumentException e) {
            type = () -> keyword.getBytes(StandardCharsets.US_ASCII);
        }
        return new AsyncCommand(new Command(type, KEY, VALUE));
    }

    /** The API-level command of the reactive API: a wrapper. */
    public static Object reactive(String keyword) {
        return new CommandWrapper(new Command(CommandType.valueOf(keyword), KEY, VALUE));
    }

    public static Object dispatch(Object connection, Object command) {
        if (connection instanceof StatefulRedisConnectionImpl) {
            return ((StatefulRedisConnectionImpl) connection).dispatch((RedisCommand) command);
        }
        return ((StatefulRedisClusterConnectionImpl) connection).dispatch((RedisCommand) command);
    }

    public static void dispatchAll(Object connection, List<?> commands) {
        List<RedisCommand> list = new ArrayList<RedisCommand>();
        for (Object c : commands) {
            list.add((RedisCommand) c);
        }
        ((StatefulRedisConnectionImpl) connection).dispatch(list);
    }

    private static RedisCommand written(Object connection, int index) {
        return ((RedisChannelHandler) connection).written.get(index);
    }

    /** The channel completes the outermost wrapper of the {@code index}-th written command. */
    public static void reply(Object connection, int index) {
        written(connection, index).complete();
    }

    public static void replyError(Object connection, int index, String message) {
        RedisCommand c = written(connection, index);
        c.getOutput().setError(message);
        c.complete();
    }

    public static void fail(Object connection, int index, Throwable t) {
        written(connection, index).completeExceptionally(t);
    }

    public static void cancel(Object connection, int index) {
        written(connection, index).cancel();
    }

    /** {@code cancel(boolean)} of the API's future. */
    public static void cancelFuture(Object command) {
        ((AsyncCommand) command).cancel(true);
    }

    /** The completion of {@code first} dispatches {@code next}, as a callback of the application does. */
    public static void chain(Object connection, Object first, Object next) {
        ((AsyncCommand) first).whenComplete((r, e) -> dispatch(connection, next));
    }
}
