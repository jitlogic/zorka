package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.client.impl.ClientMessage;

/** Fake of {@code org.apache.qpid.protonj2.client.Message}: addresses, id, application properties, body. */
public interface Message<E> {

    static <E> Message<E> create(E body) {
        return new ClientMessage<E>(body);
    }

    Object messageId() throws ClientException;

    Message<E> messageId(Object messageId) throws ClientException;

    String to() throws ClientException;

    Message<E> to(String to) throws ClientException;

    String replyTo() throws ClientException;

    Message<E> replyTo(String replyTo) throws ClientException;

    Object property(String key) throws ClientException;

    Message<E> property(String key, Object value) throws ClientException;

    E body() throws ClientException;
}
