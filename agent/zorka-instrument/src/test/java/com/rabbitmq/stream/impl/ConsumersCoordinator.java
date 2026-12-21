package com.rabbitmq.stream.impl;

import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.MessageHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The consumers coordinator of the client; the tests reach its {@code ClientSubscriptionsManager} (not public, as
 * in the client) through {@link #manager} and {@link #dispatch}.
 */
public final class ConsumersCoordinator {

    private ConsumersCoordinator() {
    }

    /** What the coordinator keeps per subscription: the stream and the application's handler. */
    static final class SubscriptionTracker {
        private final String stream;
        private final MessageHandler messageHandler;

        SubscriptionTracker(String stream, MessageHandler messageHandler) {
            this.stream = stream;
            this.messageHandler = messageHandler;
        }
    }

    /** The context of a delivery: its stream. */
    static final class TrackerContext implements MessageHandler.Context {
        private final String stream;

        TrackerContext(String stream) {
            this.stream = stream;
        }

        @Override
        public String stream() {
            return stream;
        }
    }

    /**
     * The dispatch methods of every client version, with their synthetic names and argument layouts: no other
     * method of the class ends with a {@code Message} parameter.
     */
    static final class ClientSubscriptionsManager {

        private final List<SubscriptionTracker> subscriptionTrackers;

        ClientSubscriptionsManager(List<SubscriptionTracker> subscriptionTrackers) {
            this.subscriptionTrackers = subscriptionTrackers;
        }

        private void deliver(byte subscriptionId, long offset, Message message) {
            SubscriptionTracker tracker = subscriptionTrackers != null
                ? subscriptionTrackers.get(subscriptionId & 0xFF) : null;
            if (tracker == null) {
                return;
            }
            tracker.messageHandler.handle(new TrackerContext(tracker.stream), message);
        }

        /** 0.8.0, 0.9.0. */
        private void lambda$new$3(byte subscriptionId, long offset, long timestamp, long committedChunkId,
                                  Message message) {
            deliver(subscriptionId, offset, message);
        }

        /** 0.14.0. */
        private void lambda$new$3(byte subscriptionId, long offset, long timestamp, long committedChunkId,
                                  Object chunkContext, Message message) {
            deliver(subscriptionId, offset, message);
        }

        /** 0.15.0, 0.18.0. */
        private void lambda$new$2(byte subscriptionId, long offset, long timestamp, long committedChunkId,
                                  Object chunkContext, Message message) {
            deliver(subscriptionId, offset, message);
        }

        /** 0.23.0, 1.6.0. */
        private void lambda$new$2(AtomicReference<Object> ref, byte subscriptionId, long offset, long timestamp,
                                  long committedChunkId, Object chunkContext, Message message) {
            deliver(subscriptionId, offset, message);
        }

        /** 1.12.0. */
        private void lambda$messageListener$2(byte subscriptionId, long offset, long timestamp,
                                              long committedChunkId, Object chunkContext, Message message) {
            deliver(subscriptionId, offset, message);
        }
    }

    /**
     * A manager with one tracker per stream (subscription id = index; 256 slots, the rest empty as in the client), all
     * calling {@code handler}; null streams: no list at all.
     */
    public static Object manager(List<String> streams, MessageHandler handler) {
        List<SubscriptionTracker> l = null;
        if (streams != null) {
            l = new ArrayList<SubscriptionTracker>();
            for (String s : streams) {
                l.add(s != null ? new SubscriptionTracker(s, handler) : null);
            }
            while (l.size() < 256) {
                l.add(null);
            }
        }
        return new ClientSubscriptionsManager(l);
    }

    /**
     * Runs the dispatch method of the client version {@code version} ({@code 0.8}, {@code 0.14}, {@code 0.15},
     * {@code 0.23}, {@code 1.12}) of the manager for subscription {@code id}.
     */
    public static void dispatch(Object manager, String version, int id, Message message) {
        ClientSubscriptionsManager m = (ClientSubscriptionsManager) manager;
        byte sub = (byte) id;
        switch (version) {
            case "0.8":
                m.lambda$new$3(sub, 1L, 2L, 3L, message);
                break;
            case "0.14":
                m.lambda$new$3(sub, 1L, 2L, 3L, null, message);
                break;
            case "0.15":
                m.lambda$new$2(sub, 1L, 2L, 3L, null, message);
                break;
            case "0.23":
                m.lambda$new$2(new AtomicReference<Object>(), sub, 1L, 2L, 3L, null, message);
                break;
            case "1.12":
                m.lambda$messageListener$2(sub, 1L, 2L, 3L, null, message);
                break;
            default:
                throw new IllegalArgumentException(version);
        }
    }
}
