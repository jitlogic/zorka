package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

import java.util.Map;

/** Fake of {@code org.apache.qpid.protonj2.client.Sender}. */
public interface Sender extends Link<Sender> {
    Tracker send(Message<?> message) throws ClientException;

    Tracker send(Message<?> message, Map<String, Object> deliveryAnnotations) throws ClientException;

    Tracker trySend(Message<?> message) throws ClientException;

    Tracker trySend(Message<?> message, Map<String, Object> deliveryAnnotations) throws ClientException;
}
