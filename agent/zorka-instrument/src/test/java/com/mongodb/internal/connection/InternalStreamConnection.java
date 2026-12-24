package com.mongodb.internal.connection;

import com.mongodb.connection.ServerId;
import com.mongodb.internal.async.SingleResultCallback;

/**
 * Test stub named as the driver's connection, with the overloads of driver 4.8 (session and request context) and 5.13
 * (operation context). Every command makes one event sender on the calling thread; an async one ends it later.
 */
public class InternalStreamConnection {

    private final ServerId serverId;
    private final boolean listening;
    private final Wire wire;

    /** @param listening true when a listener or command logging is on */
    public InternalStreamConnection(ServerId serverId, boolean listening, Wire wire) {
        this.serverId = serverId;
        this.listening = listening;
        this.wire = wire;
    }

    private CommandEventSender createCommandEventSender(CommandMessage message) {
        return listening ? new LoggingCommandEventSender(message) : new NoOpCommandEventSender();
    }

    /** 4.8. */
    public <T> T sendAndReceive(CommandMessage message, Object decoder, Object sessionContext, Object requestContext) {
        return exchange(message);
    }

    /** 5.13. */
    public <T> T sendAndReceive(CommandMessage message, Object decoder, Object operationContext) {
        return exchange(message);
    }

    @SuppressWarnings("unchecked")
    private <T> T exchange(CommandMessage message) {
        CommandEventSender sender = createCommandEventSender(message);
        try {
            sender.sendStartedEvent();
            T reply = (T) wire.reply(message);
            sender.sendSucceededEvent(new ResponseBuffers());
            return reply;
        } catch (RuntimeException e) {
            sender.sendFailedEvent(e);
            throw e;
        }
    }

    /** 4.8. */
    public <T> void sendAndReceiveAsync(CommandMessage message, Object decoder, Object sessionContext,
                                        Object requestContext, SingleResultCallback<T> callback) {
        send(message, callback);
    }

    /** 5.13. */
    public <T> void sendAndReceiveAsync(CommandMessage message, Object decoder, Object operationContext,
                                        SingleResultCallback<T> callback) {
        send(message, callback);
    }

    /** As the driver, gives a failure before the sender is made to the callback, inside this call. */
    private void send(CommandMessage message, SingleResultCallback<?> callback) {
        try {
            wire.encode(message);
        } catch (RuntimeException e) {
            callback.onResult(null, e);
            return;
        }
        CommandEventSender sender = createCommandEventSender(message);
        sender.sendStartedEvent();
        wire.sent(message, sender);
    }

    /** As {@code receive}, which reads one more reply of a streamed command: a sender of no command sent here. */
    public CommandEventSender receive() {
        return new NoOpCommandEventSender();
    }
}
