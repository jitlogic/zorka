package org.springframework.data.redis.listener.adapter;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.handler.HandlerMethod;

/** Fake: the listener of every {@code @RedisListener} method; keeps its errors to itself, in no method. */
public class HandlerMethodMessageListenerAdapter implements MessageListener {

    private final HandlerMethod handlerMethod;

    public HandlerMethodMessageListenerAdapter(HandlerMethod handlerMethod) {
        this.handlerMethod = handlerMethod;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            handlerMethod.getMethod().invoke(handlerMethod.getBean(), new String(message.getBody()));
        } catch (Exception e) {
            // the library logs it here
        }
    }
}
