package org.springframework.amqp.client.listener;

import org.apache.qpid.protonj2.client.Delivery;
import org.springframework.amqp.core.AmqpAcknowledgment;

/** Fake of {@code AcknowledgingProtonDeliveryListener}. */
public interface AcknowledgingProtonDeliveryListener extends ProtonDeliveryListener {

    void onDelivery(Delivery delivery, AmqpAcknowledgment acknowledgment) throws Exception;

    @Override
    default void onDelivery(Delivery delivery) throws Exception {
        onDelivery(delivery, null);
    }
}
