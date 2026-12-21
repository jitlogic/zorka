package org.springframework.amqp.client.listener;

import org.apache.qpid.protonj2.client.Delivery;
import org.springframework.amqp.client.ProtonUtils;
import org.springframework.amqp.core.AmqpAcknowledgment;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageListener;

/**
 * Fake of {@code AmqpMessagingListenerAdapter} (what {@code @AmqpListener} gives the container): decodes
 * {@code delivery.message()} first thing and calls the handler with the Spring message.
 */
public class AmqpMessagingListenerAdapter implements AcknowledgingProtonDeliveryListener {

    private final MessageListener handler;

    public AmqpMessagingListenerAdapter(MessageListener handler) {
        this.handler = handler;
    }

    @Override
    public void onDelivery(Delivery delivery, AmqpAcknowledgment acknowledgment) throws Exception {
        Message m = ProtonUtils.fromProtonMessage(delivery.message());
        m.setAmqpAcknowledgment(acknowledgment);
        handler.onMessage(m);
    }
}
