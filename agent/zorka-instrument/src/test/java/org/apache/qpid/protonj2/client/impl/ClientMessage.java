package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Message;
import org.apache.qpid.protonj2.client.exceptions.ClientException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Fake of {@code ClientMessage}; {@link #readOnly} makes every accessor throw, as a hostile message. */
public class ClientMessage<E> implements Message<E> {

    private final E body;
    private final Map<String, Object> properties = new LinkedHashMap<String, Object>();
    private Object messageId;
    private String to;
    private String replyTo;
    public volatile boolean readOnly;

    public ClientMessage(E body) {
        this.body = body;
    }

    private void check() throws ClientException {
        if (readOnly) {
            throw new ClientException("message is read only");
        }
    }

    @Override
    public Object messageId() throws ClientException {
        check();
        return messageId;
    }

    @Override
    public Message<E> messageId(Object messageId) throws ClientException {
        check();
        this.messageId = messageId;
        return this;
    }

    @Override
    public String to() throws ClientException {
        check();
        return to;
    }

    @Override
    public Message<E> to(String to) throws ClientException {
        check();
        this.to = to;
        return this;
    }

    @Override
    public String replyTo() throws ClientException {
        check();
        return replyTo;
    }

    @Override
    public Message<E> replyTo(String replyTo) throws ClientException {
        check();
        this.replyTo = replyTo;
        return this;
    }

    @Override
    public Object property(String key) throws ClientException {
        check();
        return properties.get(key);
    }

    @Override
    public Message<E> property(String key, Object value) throws ClientException {
        check();
        properties.put(key, value);
        return this;
    }

    @Override
    public E body() {
        return body;
    }

    /** The application properties (the fake Spring message's headers). */
    public Map<String, Object> headers() {
        return new LinkedHashMap<String, Object>(properties);
    }

    /** The message as encoded now (what a send puts on the wire). */
    ClientDelivery.Wire encode() {
        return new ClientDelivery.Wire(body, messageId, to, replyTo, new LinkedHashMap<String, Object>(properties));
    }

    /** The message as decoded on the receiving side from what {@link #encode} gave. */
    public static ClientMessage<Object> decode(Object body, Object messageId, String to, String replyTo,
                                              Map<String, Object> properties) {
        ClientMessage<Object> m = new ClientMessage<Object>(body);
        m.messageId = messageId;
        m.to = to;
        m.replyTo = replyTo;
        m.properties.putAll(properties);
        return m;
    }
}
