package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Delivery;
import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.Message;
import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.engine.IncomingDelivery;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fake of {@code ClientDelivery}: {@code message()} decodes once and caches (and counts its calls in
 * {@link #messageCalls}); dispositions go to the receiver's (fake) event loop, which sets the engine delivery's state
 * later, as in ProtonJ2; they throw when {@link #dispositionFails}.
 */
public class ClientDelivery implements Delivery {

    /** A message as it travels through the fake broker. */
    static final class Wire {
        final Object body;
        final Object messageId;
        final String to;
        final String replyTo;
        final Map<String, Object> properties;

        Wire(Object body, Object messageId, String to, String replyTo, Map<String, Object> properties) {
            this.body = body;
            this.messageId = messageId;
            this.to = to;
            this.replyTo = replyTo;
            this.properties = properties;
        }
    }

    private final ClientReceiver receiver;
    private final Wire wire;
    private ClientMessage<Object> cachedMessage;
    private final IncomingDelivery engine = new IncomingDelivery();
    public final AtomicInteger messageCalls = new AtomicInteger();
    public volatile boolean dispositionFails;

    ClientDelivery(ClientReceiver receiver, Wire wire) {
        this.receiver = receiver;
        this.wire = wire;
    }

    @Override
    public ClientReceiver receiver() {
        return receiver;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E> Message<E> message() {
        messageCalls.incrementAndGet();
        if (cachedMessage == null) {
            cachedMessage = ClientMessage.decode(wire.body, wire.messageId, wire.to, wire.replyTo, wire.properties);
        }
        return (Message<E>) cachedMessage;
    }

    /** The receiver's own settlement (auto-accept), not through the public API. */
    void settleInternally(DeliveryState s) {
        engine.disposition(ClientDeliveryState.asProtonType(s), true);
    }

    @Override
    public Delivery accept() throws ClientException {
        return disposition(DeliveryState.accepted(), true);
    }

    @Override
    public Delivery release() throws ClientException {
        return disposition(DeliveryState.released(), true);
    }

    @Override
    public Delivery reject(String condition, String description) throws ClientException {
        return disposition(DeliveryState.rejected(condition, description), true);
    }

    @Override
    public Delivery modified(boolean deliveryFailed, boolean undeliverableHere) throws ClientException {
        return disposition(DeliveryState.modified(deliveryFailed, undeliverableHere), true);
    }

    @Override
    public Delivery disposition(DeliveryState s, boolean settle) throws ClientException {
        if (dispositionFails) {
            throw new ClientException("delivery already settled");
        }
        receiver.disposition(engine, ClientDeliveryState.asProtonType(s), settle);
        return this;
    }

    @Override
    public Delivery settle() throws ClientException {
        receiver.disposition(engine, engine.getState(), true);
        return this;
    }

    @Override
    public boolean settled() {
        return engine.isSettled();
    }

    @Override
    public DeliveryState state() {
        return ClientDeliveryState.fromProtonType(engine.getState());
    }
}
