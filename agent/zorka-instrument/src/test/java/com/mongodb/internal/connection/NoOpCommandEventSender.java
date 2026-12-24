package com.mongodb.internal.connection;

/** Test stub named as the driver's sender without a listener. */
class NoOpCommandEventSender implements CommandEventSender {

    NoOpCommandEventSender() {
    }

    @Override
    public void sendStartedEvent() {
    }

    @Override
    public void sendFailedEvent(Throwable t) {
    }

    @Override
    public void sendSucceededEvent(ResponseBuffers responseBuffers) {
    }

    @Override
    public void sendSucceededEventForOneWayCommand() {
    }
}
