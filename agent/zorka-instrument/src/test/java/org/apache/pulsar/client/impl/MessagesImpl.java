package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.Messages;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Fake batch of received messages. */
public class MessagesImpl<T> implements Messages<T> {

    private final List<Message<T>> messages = new ArrayList<Message<T>>();

    public void add(Message<T> m) {
        messages.add(m);
    }

    @Override
    public int size() {
        return messages.size();
    }

    @Override
    public Iterator<Message<T>> iterator() {
        return messages.iterator();
    }
}
