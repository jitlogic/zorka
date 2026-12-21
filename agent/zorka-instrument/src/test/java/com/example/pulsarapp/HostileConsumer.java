package com.example.pulsarapp;

import org.apache.pulsar.client.api.Messages;
import org.apache.pulsar.client.impl.ConsumerBase;

/** A consumer whose batch receive returns a batch that cannot be iterated. */
final class HostileConsumer extends ConsumerBase<String> {

    HostileConsumer(ConsumerBase<String> like) {
        super(like.getTopic(), like.getSubscription());
    }

    @Override
    public Messages<String> batchReceive() {
        return new HostileMessages();
    }
}
