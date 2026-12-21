package com.example.pulsarapp;

import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.Messages;

import java.util.Iterator;

/** A batch whose iteration fails. */
final class HostileMessages implements Messages<String> {

    @Override
    public int size() {
        return 3;
    }

    @Override
    public Iterator<Message<String>> iterator() {
        throw new IllegalStateException("closed");
    }
}
