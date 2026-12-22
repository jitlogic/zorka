package com.example.websocket;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;

import java.util.Map;

/** A message with headers, like Spring's {@code GenericMessage}. */
public class StompMessage implements Message<Object> {

    private final Object payload;
    private final MessageHeaders headers;

    public StompMessage(Object payload, Map<String, Object> headers) {
        this.payload = payload;
        this.headers = new MessageHeaders(headers);
    }

    @Override
    public Object getPayload() {
        return payload;
    }

    @Override
    public MessageHeaders getHeaders() {
        return headers;
    }
}
