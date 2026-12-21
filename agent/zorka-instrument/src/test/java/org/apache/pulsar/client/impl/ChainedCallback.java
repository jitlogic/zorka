package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.MessageId;

import java.util.concurrent.CompletableFuture;

/** The chain of a batch (the first message's callback heads it), as both client versions keep it. */
abstract class ChainedCallback implements SendCallback {

    final CompletableFuture<MessageId> future = new CompletableFuture<MessageId>();
    SendCallback nextCallback;
    MessageImpl<?> nextMsg;

    @Override
    public SendCallback getNextSendCallback() {
        return nextCallback;
    }

    @Override
    public MessageImpl<?> getNextMessage() {
        return nextMsg;
    }

    @Override
    public CompletableFuture<MessageId> getFuture() {
        return future;
    }

    @Override
    public void addCallback(MessageImpl<?> msg, SendCallback scb) {
        ChainedCallback last = this;
        while (last.nextCallback != null) {
            last = (ChainedCallback) last.nextCallback;
        }
        last.nextCallback = scb;
        last.nextMsg = msg;
    }

    /**
     * Completes this future and the chained ones directly over the {@code nextCallback} fields (as 3.1 does), never
     * through their {@code sendComplete}.
     */
    void completeChain(Throwable e) {
        for (ChainedCallback cb = this; cb != null; cb = (ChainedCallback) cb.nextCallback) {
            if (e != null) {
                cb.future.completeExceptionally(e);
            } else {
                cb.future.complete(new MessageIdImpl(1, 1));
            }
        }
    }
}
