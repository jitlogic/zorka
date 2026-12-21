package com.example.pulsarapp;

import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.impl.LegacySendCallback;
import org.apache.pulsar.client.impl.MessageImpl;
import org.apache.pulsar.client.impl.SendCallback;

import java.util.concurrent.CompletableFuture;

/** Send callbacks whose chain cannot be walked: a throwing next, a cycle, a foreign next. */
final class HostileCallbacks {

    private HostileCallbacks() {
    }

    /** {@code getNextSendCallback()} throws. */
    static final class Throwing extends LegacySendCallback {
        @Override
        public SendCallback getNextSendCallback() {
            throw new IllegalStateException("no chain");
        }
    }

    /** The callback is its own next. */
    static final class Cyclic extends LegacySendCallback {
        @Override
        public SendCallback getNextSendCallback() {
            return this;
        }
    }

    /** The next callback is a callback of another kind, without {@code sendComplete}, whose own next throws. */
    static final class ForeignNext extends LegacySendCallback {
        @Override
        public SendCallback getNextSendCallback() {
            return new SendCallback() {
                @Override
                public SendCallback getNextSendCallback() {
                    throw new UnsupportedOperationException("foreign");
                }

                @Override
                public MessageImpl<?> getNextMessage() {
                    return null;
                }

                @Override
                public CompletableFuture<MessageId> getFuture() {
                    return null;
                }

                @Override
                public void addCallback(MessageImpl<?> msg, SendCallback scb) {
                }
            };
        }
    }
}
