package io.grpc.internal;

/** Fake of {@code io.grpc.internal.StreamListener}. */
public interface StreamListener {

    /** Fake of {@code io.grpc.internal.StreamListener.MessageProducer}: messages, not streams; null at the end. */
    interface MessageProducer {
        Object next();
    }

    void messagesAvailable(MessageProducer producer);

    void onReady();
}
