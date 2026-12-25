package com.example.redisapp;

import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisPublisher;
import io.lettuce.core.RedisURI;
import io.lettuce.core.StatefulRedisConnectionImpl;
import io.lettuce.core.cluster.StatefulRedisClusterConnectionImpl;
import io.lettuce.core.cluster.StatefulRedisClusterPubSubConnectionImpl;
import io.lettuce.core.masterreplica.StatefulRedisMasterReplicaConnectionImpl;
import io.lettuce.core.protocol.AsyncCommand;
import io.lettuce.core.protocol.Command;
import io.lettuce.core.protocol.CommandType;
import io.lettuce.core.protocol.CommandWrapper;
import io.lettuce.core.protocol.ProtocolKeyword;
import io.lettuce.core.protocol.RedisCommand;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;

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

    public static Object clusterPubSub() {
        return new StatefulRedisClusterPubSubConnectionImpl();
    }

    /**
     * A master/replica connection: the connectors of {@code MasterReplica} make it, not {@code RedisClient}, and leave
     * its database at 0 whatever that of the node connections.
     */
    public static Object masterReplica() {
        return new StatefulRedisMasterReplicaConnectionImpl(0);
    }

    /** As {@link #masterReplica}, after a {@code SELECT} on it: only its master node is in that database. */
    public static Object masterReplicaAfterSelect(int db) {
        return new StatefulRedisMasterReplicaConnectionImpl(db);
    }

    public static void tracing(Object connection) {
        ((RedisChannelHandler) connection).tracing = true;
    }

    public static void multi(Object connection) {
        ((RedisChannelHandler) connection).multi = true;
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

    /** A subscription of the reactive API, nothing dispatched yet. */
    public static Object subscription(String keyword) {
        return new RedisPublisher.RedisSubscription(new Command(CommandType.valueOf(keyword), KEY, VALUE));
    }

    public static void subscribe(Object connection, Object subscription) {
        dispatch(connection, ((RedisPublisher.RedisSubscription) subscription).getSubscriptionCommand());
    }

    /** The subscriber cancels, as a timeout of the application does. */
    public static void cancelSubscription(Object subscription) {
        ((RedisPublisher.RedisSubscription) subscription).cancel();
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

    /**
     * As {@code MasterReplicaChannelWriter} while the node connects: the {@code index}-th written command of
     * {@code connection} is dispatched on {@code node} from a second thread.
     */
    public static void handOn(Object connection, int index, Object node) throws Exception {
        onOtherThread(() -> dispatch(node, written(connection, index)));
    }

    /** As {@link #handOn}, every written command in one collection. */
    public static void handOnAll(Object connection, Object node) throws Exception {
        onOtherThread(() -> dispatchAll(node, ((RedisChannelHandler) connection).written));
    }

    private static RedisCommand written(Object connection, int index) {
        return ((RedisChannelHandler) connection).written.get(index);
    }

    /** The channel completes the outermost wrapper of the {@code index}-th written command. */
    public static void reply(Object connection, int index) {
        written(connection, index).complete();
    }

    /** As {@link #reply}, on a thread of its own, as the client's I/O thread does. */
    public static void replyOnOtherThread(Object connection, int index) throws Exception {
        onOtherThread(() -> reply(connection, index));
    }

    /** Runs the work on a second thread and joins it; what it throws there is thrown here. */
    private static void onOtherThread(Runnable work) throws Exception {
        FutureTask<Void> task = new FutureTask<Void>(work, null);
        Thread io = new Thread(task, "lettuce-nioEventLoop-1");
        io.start();
        io.join();
        task.get();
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
