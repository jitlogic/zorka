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
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.core.bridge.ServiceFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The services behind {@link Bridge}: those of the Agent, which ones of the application it takes, and who has registered
 * one. Filled before {@link Bridge#open} publishes it, and not changed afterwards but for the registrations.
 */
final class ServiceRegistry {

    private static final Logger log = LoggerFactory.getLogger(ServiceRegistry.class);

    private final Map<String, Object> offered = new HashMap<String, Object>();
    private final Map<String, Slot<?>> slots = new HashMap<String, Slot<?>>();

    /**
     * Takes services of the application under this name. Of several registrations the oldest is active, the others wait
     * for their turn.
     *
     * @param waitingMessage logged once when a registration has to wait; null for none
     */
    <T> void accept(String name, String waitingMessage, Acceptor<T> acceptor) {
        slots.put(name, new Slot<T>(name, waitingMessage, acceptor));
    }

    /**
     * Offers a service of the Agent under this name. What it throws is a failure and null for the caller, also when an
     * argument is of a wrong type.
     */
    <A, R> void offer(String name, Function<A, R> service) {
        ServiceFailures failures = new ServiceFailures(name);
        Function<A, R> guarded = argument -> {
            try {
                return service.apply(argument);
            } catch (Throwable e) {
                failures.failed(e);
                return null;
            }
        };
        offered.put(name, guarded);
    }

    /** Offers a service of the Agent that has several operations. @param operations not changed any more; none throws */
    void offer(String name, Map<String, Object> operations) {
        offered.put(name, operations);
    }

    /** See {@link Bridge#provide}. */
    Runnable provide(String name, Object service) {
        ServiceFailures failures = new ServiceFailures(name);
        try {
            if (name == null || service == null) {
                throw new IllegalArgumentException("a service and its name must not be null");
            }
            Slot<?> slot = slots.get(name);
            if (slot != null) {
                return slot.register(service, failures);
            }
            log.debug("The service " + name + " is not taken by this Runtime.");
        } catch (Throwable e) {
            failures.failed(e);
        }
        return Bridge.NOTHING;
    }

    /** See {@link Bridge#find}. */
    Object find(String name) {
        return offered.get(name);
    }

    /** One name: its registrations in their order. The first one is active. */
    private static final class Slot<T> {

        private final String name;
        private final String waitingMessage;
        private final Acceptor<T> acceptor;
        /** Those of the acceptor itself: the ones of a registration are closed when it is deactivated. */
        private final ServiceFailures failures;
        /** Guarded by this, as every call of {@code activate} and {@code deactivate}. */
        private final List<Registration<T>> registrations = new ArrayList<Registration<T>>();
        /** Guarded by this. */
        private boolean waitingMessageGiven;

        Slot(String name, String waitingMessage, Acceptor<T> acceptor) {
            this.name = name;
            this.waitingMessage = waitingMessage;
            this.acceptor = acceptor;
            this.failures = new ServiceFailures(name);
        }

        /** Throws only when nothing is registered. */
        Runnable register(Object service, ServiceFailures own) {
            T consumer = acceptor.unpack(service, own);
            if (consumer == null) {
                throw new IllegalArgumentException("not a service " + name);
            }
            Registration<T> registration = new Registration<T>(this, consumer, own);
            boolean tell = false;
            synchronized (this) {
                registrations.add(registration);
                if (registrations.size() == 1) {
                    activate(consumer);
                } else if (waitingMessage != null && !waitingMessageGiven) {
                    waitingMessageGiven = true;
                    tell = true;
                }
            }
            if (tell) {
                try {
                    log.warn(waitingMessage);
                } catch (Throwable e) {
                    failures.failed(e);
                }
            }
            return registration;
        }

        synchronized void remove(Registration<T> registration) {
            T consumer = registration.consumer;
            if (consumer == null) {
                return;
            }
            registration.consumer = null;
            registration.failures.close();
            boolean active = registrations.get(0) == registration;
            registrations.remove(registration);
            if (active) {
                try {
                    acceptor.deactivate(consumer);
                } catch (Throwable e) {
                    failures.failed(e);
                }
                if (!registrations.isEmpty()) {
                    activate(registrations.get(0).consumer);
                }
            }
        }

        private void activate(T consumer) {
            try {
                acceptor.activate(consumer);
            } catch (Throwable e) {
                failures.failed(e);
            }
        }
    }

    /** What the application gets for a service: its removal. */
    private static final class Registration<T> implements Runnable {

        private final Slot<T> slot;
        private final ServiceFailures failures;
        /** Null once it is removed; guarded by the slot. */
        private T consumer;

        Registration(Slot<T> slot, T consumer, ServiceFailures failures) {
            this.slot = slot;
            this.consumer = consumer;
            this.failures = failures;
        }

        @Override
        public void run() {
            slot.remove(this);
        }
    }
}
