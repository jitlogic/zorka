package com.rabbitmq.client.amqp;

/** Fake of {@code com.rabbitmq.client.amqp.Publisher}: the outcome reaches the callback on the client's executor. */
public interface Publisher extends AutoCloseable {

    Message message();

    Message message(byte[] body);

    void publish(Message message, Callback callback);

    @Override
    void close();

    /** The application's outcome callback. */
    interface Callback {
        void handle(Context context);
    }

    /** The outcome of a publish. */
    interface Context {
        Message message();

        Status status();

        Throwable failureCause();
    }

    /** The broker's outcome. */
    enum Status {
        ACCEPTED, REJECTED, RELEASED
    }
}
