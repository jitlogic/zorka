package com.example.redisapp;

import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.CommandObject;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisSocketFactory;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisSocketFactory;
import redis.clients.jedis.Keyword;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.Transaction;
import redis.clients.jedis.exceptions.JedisDataException;
import redis.clients.jedis.exceptions.JedisException;

/**
 * Commands through the Jedis fakes; the tests reach them through {@code TransformingLoader.call} with JDK types only.
 */
public final class JedisScenarios {

    public static final String KEY = "secret-key-1";
    public static final String VALUE = "secret-value-1";

    private JedisScenarios() {
    }

    public static Object jedis(String host, int port) {
        return new Jedis(new Connection(new DefaultJedisSocketFactory(new HostAndPort(host, port))));
    }

    /** A connection over a socket factory of the application, which has no host and port. */
    public static Object custom() {
        return new Jedis(new Connection(new JedisSocketFactory() {
        }));
    }

    private static Connection connection(Object jedis) {
        return ((Jedis) jedis).getConnection();
    }

    private static CommandArguments arguments(String command) {
        return new CommandArguments(new Keyword(command)).add(KEY).add(VALUE);
    }

    /** {@code executeCommand(CommandObject)}, {@code (CommandArguments)} or {@code (ProtocolCommand)}. */
    public static Object execute(Object jedis, String overload, String command) {
        switch (overload) {
            case "object":
                return connection(jedis).executeCommand(new CommandObject<Object>(arguments(command)));
            case "arguments":
                return connection(jedis).executeCommand(arguments(command));
            default:
                return connection(jedis).executeCommand(new Keyword(command));
        }
    }

    public static Object direct(Object jedis, String method) {
        Jedis j = (Jedis) jedis;
        switch (method) {
            case "ping":
                return j.ping();
            case "ping(message)":
                return j.ping(VALUE);
            case "select":
                return j.select(1);
            case "publish":
                return j.publish(KEY, VALUE);
            case "watch":
                return j.watch(KEY);
            case "unwatch":
                return j.unwatch();
            case "flushDB":
                return j.flushDB();
            case "flushAll":
                return j.flushAll();
            case "dbSize":
                return j.dbSize();
            case "info":
                return j.info();
            case "echo":
                return j.echo(VALUE);
            default:
                return j.get(KEY);
        }
    }

    public static Object exec(Object jedis) {
        return new Transaction(connection(jedis)).exec();
    }

    public static Object discard(Object jedis) {
        return new Transaction(connection(jedis)).discard();
    }

    /** Queues {@code width} commands and syncs. */
    public static void pipeline(Object jedis, int width, boolean returnAll) {
        Pipeline p = queued(jedis, width);
        if (returnAll) {
            p.syncAndReturnAll();
        } else {
            p.sync();
        }
    }

    public static void syncThenClose(Object jedis, int width) {
        Pipeline p = queued(jedis, width);
        p.sync();
        p.close();
    }

    private static Pipeline queued(Object jedis, int width) {
        Pipeline p = new Pipeline(connection(jedis));
        for (int i = 0; i < width; i++) {
            p.set(KEY + i, VALUE);
        }
        return p;
    }

    /** Every later read of the connection throws this; returns it. */
    public static Throwable failWith(Object jedis, boolean reply, String message) {
        RuntimeException e = reply ? new JedisDataException(message) : new JedisException(message);
        connection(jedis).failure = e;
        return e;
    }
}
