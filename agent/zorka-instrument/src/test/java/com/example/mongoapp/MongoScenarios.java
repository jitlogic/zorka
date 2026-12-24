package com.example.mongoapp;

import com.mongodb.MongoCommandException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.ServerAddress;
import com.mongodb.connection.ConnectionPoolSettings;
import com.mongodb.connection.ServerId;
import com.mongodb.internal.async.SingleResultCallback;
import com.mongodb.internal.connection.CommandEventSender;
import com.mongodb.internal.connection.CommandMessage;
import com.mongodb.internal.connection.CommandMessage48;
import com.mongodb.internal.connection.CommandMessage513;
import com.mongodb.internal.connection.DefaultConnectionPool;
import com.mongodb.internal.connection.InternalStreamConnection;
import com.mongodb.internal.connection.ResponseBuffers;
import com.mongodb.internal.connection.Wire;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.messaging.ChangeStreamTask;
import org.springframework.data.mongodb.core.messaging.Message;
import org.springframework.data.mongodb.core.messaging.TailableCursorTask;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Commands through the MongoDB driver fakes; the tests reach them through {@code TransformingLoader.call} with JDK
 * types only. A command is its keys and values in turn; the value {@code "1"} is a number.
 */
public final class MongoScenarios {

    private static final ServerId SERVER = new ServerId(new ServerAddress("mongo-1", 27017));

    private MongoScenarios() {
    }

    static InternalStreamConnection connection(boolean listening, Wire wire) {
        return new InternalStreamConnection(SERVER, listening, wire);
    }

    /** @param version {@code 4.8} or {@code 5.13}: the shape of the message */
    static CommandMessage message(String version, String... command) {
        BsonDocument doc = new BsonDocument();
        for (int i = 0; i < command.length; i += 2) {
            if ("1".equals(command[i + 1])) {
                doc.append(command[i], new BsonInt32(1));
            } else {
                doc.append(command[i], command[i + 1]);
            }
        }
        return "4.8".equals(version) ? new CommandMessage48("shop", doc) : new CommandMessage513("shop", doc);
    }

    static RuntimeException failure(String outcome) {
        switch (outcome) {
            case "command error":
                return new MongoCommandException(2, "unknown operator: $badOperator, reply {\"s\": \"s3cret\"}");
            case "timeout":
                return new MongoTimeoutException("timed out");
            default:
                return null;
        }
    }

    /** One sync command; the outcome {@code ok} returns its reply, any other throws its exception. */
    public static Object sync(String version, final String outcome, String... command) {
        InternalStreamConnection c = connection(false, new Wire() {
            @Override
            public Object reply(CommandMessage message) {
                RuntimeException e = failure(outcome);
                if (e != null) {
                    throw e;
                }
                return "ok";
            }
        });
        CommandMessage message = message(version, command);
        return "4.8".equals(version) ? c.sendAndReceive(message, null, null, null)
            : c.sendAndReceive(message, null, null);
    }

    private static void send(InternalStreamConnection c, String version, String... command) {
        CommandMessage message = message(version, command);
        if ("4.8".equals(version)) {
            c.sendAndReceiveAsync(message, null, null, null, null);
        } else {
            c.sendAndReceiveAsync(message, null, null, null);
        }
    }

    /** One end of an async command: {@code succeeded}, {@code one-way}, or a failed outcome of {@link #failure}. */
    static void end(CommandEventSender sender, String how) {
        switch (how) {
            case "succeeded":
                sender.sendSucceededEvent(new ResponseBuffers());
                break;
            case "one-way":
                sender.sendSucceededEventForOneWayCommand();
                break;
            default:
                sender.sendFailedEvent(failure(how));
        }
    }

    static void onIoThread(Runnable work) {
        Thread io = new Thread(work, "nio-1");
        io.start();
        try {
            io.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One async command that gets these ends in turn, on another thread. */
    public static void async(String version, boolean listening, final String[] ends, String... command) {
        final CommandEventSender[] sent = new CommandEventSender[1];
        send(connection(listening, new Wire() {
            @Override
            public void sent(CommandMessage message, CommandEventSender sender) {
                sent[0] = sender;
            }
        }), version, command);
        onIoThread(() -> {
            for (String how : ends) {
                end(sent[0], how);
            }
        });
    }

    private static final Wire ANSWERED_AT_ONCE = new Wire() {
        @Override
        public void sent(CommandMessage message, CommandEventSender sender) {
            end(sender, "succeeded");
        }
    };

    /** A sender of {@code receive}, made outside any async command, and its end. */
    public static void receive() {
        end(connection(false, ANSWERED_AT_ONCE).receive(), "succeeded");
    }

    /** An async command on {@code outer} that sends one on {@code inner} before or after its own sender is made. */
    public static void nested(final boolean before) {
        send(connection(false, new Wire() {
            @Override
            public void encode(CommandMessage message) {
                if (before) {
                    inner();
                }
            }

            @Override
            public void sent(CommandMessage message, CommandEventSender sender) {
                if (!before) {
                    inner();
                    receive();
                }
                end(sender, "succeeded");
            }

            private void inner() {
                send(connection(true, ANSWERED_AT_ONCE), "5.13", "find", "inner");
            }
        }), "5.13", "find", "outer");
    }

    /** An async {@code insert} that fails before its sender is made; the driver runs the callback inside the call. */
    private static void failToEncode(SingleResultCallback<Object> callback) {
        connection(false, new Wire() {
            @Override
            public void encode(CommandMessage message) {
                throw new IllegalStateException("too large");
            }
        }).sendAndReceiveAsync(message("5.13", "insert", "items"), null, null, callback);
    }

    /** {@link #failToEncode}, whose callback may throw, then a sender of {@code receive} on the same thread. */
    public static void failingToEncode(boolean callbackThrows) {
        final Throwable[] failure = new Throwable[1];
        try {
            failToEncode((r, t) -> {
                failure[0] = t;
                if (callbackThrows) {
                    throw new IllegalStateException("callback");
                }
            });
        } catch (IllegalStateException e) {
            if (!callbackThrows) {
                throw e;
            }
        }
        if (failure[0] == null) {
            throw new AssertionError("no failure");
        }
        receive();
    }

    /** {@link #failToEncode}, whose callback falls back to a command of the sync driver. */
    public static void failingToEncodeThenSync(String... command) {
        failToEncode((r, t) -> sync("5.13", "ok", command));
    }

    /** A reactive command through the pool, on a connection that is open or has to be opened first. */
    public static void pooled(boolean open) {
        new DefaultConnectionPool(SERVER, new ConnectionPoolSettings(10)).getAsync(
            connection(false, ANSWERED_AT_ONCE), open, c -> {
                c.sendAndReceiveAsync(message("5.13", "find", "items"), null, null, null);
                // a later command of the same checkout
                c.sendAndReceiveAsync(message("5.13", "getMore", "1", "collection", "items"), null, null, null);
            });
    }

    /** {@link #pooled} inside a request; the tests make this method a Span. */
    public static void request(boolean open) {
        pooled(open);
    }

    /** A pool of the server with these counts. */
    public static Object pool(int maxSize, int inUse, int available) {
        DefaultConnectionPool pool = new DefaultConnectionPool(SERVER, new ConnectionPoolSettings(maxSize));
        pool.pool().set(inUse, available);
        return pool;
    }

    public static void setPool(Object pool, int inUse, int available) {
        ((DefaultConnectionPool) pool).pool().set(inUse, available);
    }

    /** A checkout that times out. */
    public static void timeOut(Object pool) {
        ((DefaultConnectionPool) pool).timeOut();
    }

    /** As {@code MongoTemplate}. */
    public static final class MongoTemplate implements MongoOperations {

        @Override
        public <T> T insert(T entity) {
            sync("5.13", "ok", "insert", "items");
            return entity;
        }

        @Override
        public <T> List<T> find(Object query, Class<T> entityClass) {
            sync("5.13", query != null ? "ok" : "command error", "find", "items");
            return Collections.emptyList();
        }

        @Override
        public <T> T findOne(Object query, Class<T> entityClass) {
            find(query, entityClass);
            sync("5.13", "ok", "find", "items");
            return null;
        }

        @Override
        public Object getConverter() {
            sync("5.13", "ok", "find", "items");
            return null;
        }
    }

    /** One call of a template method. */
    public static void template(String method) {
        MongoTemplate t = new MongoTemplate();
        switch (method) {
            case "insert":
                t.insert("item");
                break;
            case "find":
                t.find("query", String.class);
                break;
            case "failing find":
                t.find(null, String.class);
                break;
            case "findOne":
                t.findOne("query", String.class);
                break;
            case "getConverter":
                t.getConverter();
                break;
            default:
                throw new IllegalArgumentException(method);
        }
    }

    private static Message<Object, Object> event(final String database, final String collection) {
        return new Message<Object, Object>() {
            @Override
            public Object getBody() {
                return "s3cret";
            }

            @Override
            public MessageProperties getProperties() {
                return new MessageProperties(database, collection);
            }
        };
    }

    /** A container thread that gets one event; the listener finds an item, or throws. */
    public static void event(boolean changeStream, final boolean failing) {
        Consumer<Message<Object, Object>> listener = m -> {
            if (failing) {
                throw new IllegalStateException("listener");
            }
            sync("5.13", "ok", "find", "items");
        };
        List<Message<Object, Object>> events = Collections.singletonList(event("shop", "events"));
        onIoThread(changeStream ? new ChangeStreamTask(events, listener) : new TailableCursorTask(events, listener));
    }

    /** A request that fails with an exception of the driver, or one that wraps it; the tests make it a Span. */
    public static void failingRequest(String outcome, boolean wrapped) {
        try {
            sync("5.13", outcome, "find", "items");
        } catch (RuntimeException e) {
            throw wrapped ? new IllegalStateException("cannot find: " + e.getMessage(), e) : e;
        }
    }
}
