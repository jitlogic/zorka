/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.metrics;

import com.jitlogic.zorka.core.bridge.ServiceFailures;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The subscribers of the declared metrics (Agent design § 3, "Kinds of call", periodic). Each one gets the state when it
 * subscribes, and the changes after a cycle of the {@link MetricCollector}. Only the Embedded Agent has any.
 *
 * <p>Order of the locks: subscriber, then {@link MetricStore}. {@link #publish} must not be called under the store's.</p>
 */
public final class MetricSubscriptions {

    /** Name of the service that {@link #subscribe} is. */
    public static final String SERVICE = "metrics";

    private final MetricRowSource source;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<Subscriber>();

    public MetricSubscriptions(MetricRowSource source) {
        this.source = source;
    }

    /**
     * Calls the consumer with all rows, also when there are none, on this thread and before returning. After that the
     * collector's thread calls it with changes, one call at a time. A consumer that throws stays subscribed, but does not
     * get the rows of that call again.
     *
     * @return ends the subscription, at once: it does not wait for a call that is running. Further calls do nothing
     */
    public Runnable subscribe(Consumer<List<Object[]>> consumer) {
        Subscriber subscriber = new Subscriber(Objects.requireNonNull(consumer, "consumer"), source.open());
        // In the list first: a removal of the last metric in between would never reach the subscriber. And its lock
        // before that: the collector must not make the first call.
        synchronized (subscriber) {
            subscribers.add(subscriber);
            subscriber.call(true);
        }
        return subscriber;
    }

    boolean isEmpty() {
        return subscribers.isEmpty();
    }

    /** Gives each subscriber its changes. Never throws. */
    void publish() {
        for (Subscriber subscriber : subscribers) {
            subscriber.call(false);
        }
    }

    /** Is also what ends the subscription. */
    private final class Subscriber implements Runnable {

        /** Closed when the subscription has ended. */
        private final ServiceFailures failures = new ServiceFailures(SERVICE);
        private volatile Consumer<List<Object[]>> consumer;
        private volatile MetricRowSource.View view;

        Subscriber(Consumer<List<Object[]>> consumer, MetricRowSource.View view) {
            this.consumer = consumer;
            this.view = view;
        }

        /** The lock makes it one call at a time. */
        synchronized void call(boolean first) {
            Consumer<List<Object[]>> to = consumer;
            MetricRowSource.View from = view;
            if (to == null || from == null) {
                return;
            }
            try {
                List<Object[]> rows = from.changes();
                if ((first || !rows.isEmpty()) && !failures.isClosed()) {
                    to.accept(rows);
                }
            } catch (Throwable e) {
                failures.failed(e);
            }
        }

        /** Without the lock: it neither waits for a running call nor blocks one that ends its own subscription. */
        @Override
        public void run() {
            failures.close();
            consumer = null;
            view = null;
            subscribers.remove(this);
        }
    }
}
