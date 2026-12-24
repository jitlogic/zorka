package com.mongodb.internal.connection;

import com.mongodb.MongoTimeoutException;
import com.mongodb.connection.ConnectionPoolSettings;
import com.mongodb.connection.ServerId;
import com.mongodb.internal.async.SingleResultCallback;

import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Test stub named as the driver's pool. An async checkout is a {@link Task} run by a worker thread: with an open
 * connection the command is sent inside {@code execute}; a new one is opened first, and the command is sent from the
 * callback of the opening, on an I/O thread, after {@code execute} has returned.
 */
public class DefaultConnectionPool {

    private final ConcurrentPool<InternalStreamConnection> pool;
    private final ConnectionPoolSettings settings;
    private final ServerId serverId;

    public DefaultConnectionPool(ServerId serverId, ConnectionPoolSettings settings) {
        this(serverId, settings, null);
    }

    public DefaultConnectionPool(ServerId serverId, ConnectionPoolSettings settings, Object internalSettings) {
        this.serverId = serverId;
        this.settings = settings;
        this.pool = new ConcurrentPool<InternalStreamConnection>();
    }

    public ConcurrentPool<?> pool() {
        return pool;
    }

    /** A checkout that waits too long. */
    public void timeOut() {
        throw createTimeoutException(null);
    }

    private MongoTimeoutException createTimeoutException(Object timeout) {
        return new MongoTimeoutException("Timed out waiting for a connection");
    }

    /** Checks a connection out on a worker thread; returns when {@code work} has run. */
    public void getAsync(InternalStreamConnection connection, boolean open, Consumer<PooledConnection> work) {
        final Task task = new Task(new PooledConnection(connection), open, work);
        Threads.run("AsyncGetter-1-thread-1", task::execute);
        task.awaitOpening();
    }

    /** Threads of the fakes. */
    static final class Threads {

        static Thread start(String name, Runnable work) {
            Thread t = new Thread(work, name);
            t.start();
            return t;
        }

        static void join(Thread t) {
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        static void run(String name, Runnable work) {
            join(start(name, work));
        }
    }

    /** One async checkout. */
    final class Task {

        private final PooledConnection connection;
        private final boolean open;
        private final Consumer<PooledConnection> action;

        Task(PooledConnection connection, boolean open, Consumer<PooledConnection> action) {
            this.connection = connection;
            this.open = open;
            this.action = action;
        }

        void execute() {
            if (open) {
                action.accept(connection);
            } else {
                connection.openAsync((r, t) -> action.accept(connection));
            }
        }

        void awaitOpening() {
            if (connection.opening != null) {
                connection.executed.countDown();
                Threads.join(connection.opening);
            }
        }
    }

    /** One checkout of a connection. */
    public class PooledConnection {

        private final InternalStreamConnection wrapped;
        private final CountDownLatch executed = new CountDownLatch(1);
        private volatile Thread opening;

        PooledConnection(InternalStreamConnection wrapped) {
            this.wrapped = wrapped;
        }

        public void openAsync(final SingleResultCallback<Void> callback) {
            opening = Threads.start("IOExecutor-1-thread-1", () -> {
                try {
                    executed.await(); // execute() has returned by then
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                callback.onResult(null, null);
            });
        }

        public <T> void sendAndReceiveAsync(CommandMessage message, Object decoder, Object operationContext,
                                            SingleResultCallback<T> callback) {
            wrapped.sendAndReceiveAsync(message, decoder, operationContext, callback);
        }
    }
}
