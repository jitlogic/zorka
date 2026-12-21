package org.apache.pulsar.client.impl;

/** A send callback in the shape of pulsar-client 3.1 ({@code ProducerImpl$1}): {@code sendComplete(Exception)}. */
public class LegacySendCallback extends ChainedCallback {

    public void sendComplete(Exception e) {
        completeChain(e);
    }
}
