package com.mongodb.internal.connection;

/** Test stub named as the driver's sender of the events of one command. */
public interface CommandEventSender {

    void sendStartedEvent();

    void sendFailedEvent(Throwable t);

    void sendSucceededEvent(ResponseBuffers responseBuffers);

    void sendSucceededEventForOneWayCommand();
}
