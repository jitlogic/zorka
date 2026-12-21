package com.rabbitmq.client.amqp;

/** Fake of {@code com.rabbitmq.client.amqp.Consumer}: a handler per delivery, which settles it. */
public interface Consumer extends AutoCloseable {

    @Override
    void close();

    /** Handles one delivery. */
    interface MessageHandler {
        void handle(Context context, Message message);
    }

    /** Settles a delivery. */
    interface Context {
        void accept();

        void discard();

        void requeue();
    }
}
