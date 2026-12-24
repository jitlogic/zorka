package com.mongodb.internal.connection;

import org.bson.BsonDocument;

/** Test stub named as the driver's sender with a listener or command logging. */
class LoggingCommandEventSender implements CommandEventSender {

    private final CommandMessage message;
    private int succeeded;

    LoggingCommandEventSender(CommandMessage message) {
        this.message = message;
    }

    @Override
    public void sendStartedEvent() {
    }

    @Override
    public void sendFailedEvent(Throwable t) {
    }

    @Override
    public void sendSucceededEvent(ResponseBuffers responseBuffers) {
        sendSucceededEvent(new BsonDocument());
    }

    @Override
    public void sendSucceededEventForOneWayCommand() {
        sendSucceededEvent(new BsonDocument());
    }

    private void sendSucceededEvent(BsonDocument reply) {
        succeeded++;
    }
}
