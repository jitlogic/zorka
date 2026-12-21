package org.springframework.amqp.client.listener;

import org.apache.qpid.protonj2.client.Delivery;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageListener;

/** Fake of {@code ProtonDeliveryListener}: gets the raw delivery. */
public interface ProtonDeliveryListener extends MessageListener {

    void onDelivery(Delivery delivery) throws Exception;

    @Override
    default void onMessage(Message message) {
        throw new UnsupportedOperationException("onDelivery only");
    }
}
