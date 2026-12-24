package org.springframework.data.redis.listener;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;

import java.util.function.Consumer;

/** Fake: {@code processMessage} catches every error of the listener, as the library's does. */
public class RedisMessageListenerContainer {

    private final Consumer<Throwable> errorHandler;

    public RedisMessageListenerContainer(Consumer<Throwable> errorHandler) {
        this.errorHandler = errorHandler;
    }

    /** The dispatch: as in the library, a message of a channel subscription comes with its channel as the pattern. */
    public void deliver(MessageListener listener, Message message, byte[] pattern) {
        processMessage(listener, message, pattern != null ? pattern : message.getChannel());
    }

    protected void processMessage(MessageListener listener, Message message, byte[] pattern) {
        try {
            listener.onMessage(message, pattern);
        } catch (Throwable e) {
            handleListenerException(e);
        }
    }

    protected void handleListenerException(Throwable e) {
        errorHandler.accept(e);
    }
}
