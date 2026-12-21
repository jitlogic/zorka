package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.MessageId;

/** Fake message id: ledger and entry. */
public final class MessageIdImpl implements MessageId {

    private final long ledger;
    private final long entry;

    public MessageIdImpl(long ledger, long entry) {
        this.ledger = ledger;
        this.entry = entry;
    }

    @Override
    public String toString() {
        return ledger + ":" + entry + ":-1";
    }
}
