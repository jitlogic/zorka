package org.springframework.amqp.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.client.impl.ClientMessage;
import org.springframework.amqp.core.Message;

/** Fake of {@code org.springframework.amqp.client.ProtonUtils}. */
public final class ProtonUtils {

    private ProtonUtils() {
    }

    public static Message fromProtonMessage(org.apache.qpid.protonj2.client.Message<?> message)
        throws ClientException {
        return new Message(message.body(), ((ClientMessage<?>) message).headers());
    }
}
