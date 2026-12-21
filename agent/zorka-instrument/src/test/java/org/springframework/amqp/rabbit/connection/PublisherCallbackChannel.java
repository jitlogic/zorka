package org.springframework.amqp.rabbit.connection;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Return;

/**
 * Fake of {@code org.springframework.amqp.rabbit.connection.PublisherCallbackChannel}; {@code getNextPublishSeqNo}
 * stands for the one of amqp-client's {@code Channel}.
 */
public interface PublisherCallbackChannel extends Channel {

    long getNextPublishSeqNo();

    void addPendingConfirm(Listener listener, long seq, PendingConfirm pendingConfirm);

    /** Fake of {@code PublisherCallbackChannel.Listener}. */
    interface Listener {

        void handleConfirm(PendingConfirm pendingConfirm, boolean ack);

        void handleReturn(Return returned);

        boolean isConfirmListener();
    }
}
