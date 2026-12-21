package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.Message;
import org.apache.qpid.protonj2.client.Sender;
import org.apache.qpid.protonj2.client.Tracker;
import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.engine.OutgoingDelivery;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Fake of {@code ClientSender}: all four sends funnel into the private {@code sendMessage}, which encodes the message
 * before it makes the tracker. Options of the test: {@link #presettled} ({@code AT_MOST_ONCE}), {@link #noCredit}
 * ({@code trySend} gives null), {@link #outcomeInSend} (the peer's outcome arrives before {@code send} returns) and
 * {@link #fails} (the send throws). As in the client, a tracker's local {@code settle()} or {@code disposition} only
 * queues the change of the engine delivery on the connection's event loop ({@link #runEventLoop}).
 */
public class ClientSender extends ClientLinkType<Sender> implements Sender {

    public volatile boolean presettled;
    public volatile boolean noCredit;
    public volatile DeliveryState outcomeInSend;
    public volatile ClientException fails;

    private final List<Runnable> eventLoop = new ArrayList<Runnable>();

    ClientSender(ClientConnection connection, String address, boolean dynamic) {
        super(connection, address, dynamic);
    }

    @Override
    public Tracker send(Message<?> message) throws ClientException {
        return sendMessage(message, null, true);
    }

    @Override
    public Tracker send(Message<?> message, Map<String, Object> deliveryAnnotations) throws ClientException {
        return sendMessage(message, deliveryAnnotations, true);
    }

    @Override
    public Tracker trySend(Message<?> message) throws ClientException {
        return sendMessage(message, null, false);
    }

    @Override
    public Tracker trySend(Message<?> message, Map<String, Object> deliveryAnnotations) throws ClientException {
        return sendMessage(message, deliveryAnnotations, false);
    }

    private Tracker sendMessage(Message<?> message, Map<String, Object> annotations, boolean waitForCredit)
        throws ClientException {
        if (fails != null) {
            throw fails;
        }
        if (!waitForCredit && noCredit) {
            return null;
        }
        ClientDelivery.Wire wire = ((ClientMessage<?>) message).encode();
        connection.enqueue(address != null ? address : wire.to, wire);
        ClientTracker t = new ClientTracker(this, new OutgoingDelivery(presettled));
        DeliveryState outcome = outcomeInSend;
        if (outcome != null && !presettled) {
            t.outgoing().remotelyUpdated(outcome, true);
        }
        return t;
    }

    void disposition(final OutgoingDelivery delivery, final DeliveryState state, final boolean settle)
            throws ClientException {
        synchronized (eventLoop) {
            eventLoop.add(() -> delivery.disposition(state, settle));
        }
    }

    /** Runs what the event loop has queued (test access). */
    public void runEventLoop() {
        List<Runnable> tasks;
        synchronized (eventLoop) {
            tasks = new ArrayList<Runnable>(eventLoop);
            eventLoop.clear();
        }
        for (Runnable t : tasks) {
            t.run();
        }
    }
}
