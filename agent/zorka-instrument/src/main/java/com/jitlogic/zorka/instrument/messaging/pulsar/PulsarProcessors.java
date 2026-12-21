/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ARG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.CB;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.CONSUMER;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.COUNT;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ERR;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSGS;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSG_ID;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.REDELIVERY;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.RET;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.THIS;

/** Custom processors of the {@code messaging/pulsar} Probes; none throws into the application. */
final class PulsarProcessors {

    /** Most callbacks of one batch chain walked by {@link SendChainEnd}. */
    static final int MAX_CHAIN = 10000;

    private PulsarProcessors() {
    }

    /** The producer's topic ({@code ProducerBase.getTopic()} of {@code THIS}) as destination and partition. */
    static final class ProducerTopic implements SpyProcessor {
        private final Dyn dyn;

        ProducerTopic(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object p = rec.get(THIS);
                PulsarProducer producer = p != null ? dyn.as(PulsarProducer.class, p) : null;
                if (producer != null) {
                    PulsarFields.topic(rec, producer.getTopic());
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /**
     * Ends the send Async Spans of a completed callback and of the callbacks chained to it (a batch: the client
     * completes the chained futures without calling their {@code sendComplete}), each through the given chain on a
     * record of its own ({@code CB}, {@code ERR} and {@code Spy.ERROR_TYPE} for a {@code Throwable}). Stops after
     * {@link #MAX_CHAIN} callbacks, at a null next callback or at a failing {@code getNextSendCallback()}.
     */
    static final class SendChainEnd implements SpyProcessor {
        private final Dyn dyn;
        private final SpyProcessor perCallback;

        SendChainEnd(Dyn dyn, SpyProcessor perCallback) {
            this.dyn = dyn;
            this.perCallback = perCallback;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object cb = rec.get(THIS);
                Object err = rec.get(ERR);
                String errorType = err instanceof Throwable ? err.getClass().getName() : null;
                for (int i = 0; cb != null && i < MAX_CHAIN; i++) {
                    end(cb, err, errorType);
                    PulsarSendCallback view = dyn.as(PulsarSendCallback.class, cb);
                    cb = view != null ? view.getNextSendCallback() : null;
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }

        private void end(Object cb, Object err, String errorType) {
            try {
                Map<String, Object> r = new HashMap<String, Object>();
                r.put(CB, cb);
                r.put(ERR, err);
                if (errorType != null) {
                    r.put(Spy.ERROR_TYPE, errorType);
                }
                perCallback.process(r);
            } catch (Throwable e) {
                // never into the application
            }
        }
    }

    /** Where {@link ConsumerFields} finds the messages of a call. */
    enum Source {
        /** {@code MSG}: one message (record listener). */
        MESSAGE,
        /** {@code ARG}: a {@code List} of messages (batch listener). */
        BATCH,
        /** {@code RET}: the result of a receive, one message or a {@code Messages}; null stops the chain. */
        RESULT
    }

    /**
     * The consumer side of a call: {@link MessagingMetrics#GROUP} (the subscription of {@code CONSUMER}), the
     * messages as an agent-owned array in {@link PulsarFields#MSGS} and their number in {@link PulsarFields#COUNT},
     * destination and partition of the first message; for a single message also its id, its redelivery count (when
     * above 0) and, with {@code contextHeaders}, the trace context headers among its properties.
     */
    static final class ConsumerFields implements SpyProcessor {
        private final Dyn dyn;
        private final Source source;
        private final boolean contextHeaders;

        ConsumerFields(Dyn dyn, Source source, boolean contextHeaders) {
            this.dyn = dyn;
            this.source = source;
            this.contextHeaders = contextHeaders;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            Object[] msgs;
            boolean single;
            try {
                Object v = rec.get(source == Source.MESSAGE ? MSG : source == Source.BATCH ? ARG : RET);
                if (v == null && source == Source.RESULT) {
                    return null;
                }
                single = source == Source.MESSAGE || (source == Source.RESULT && !(v instanceof Iterable));
                msgs = single ? (v != null ? new Object[]{v} : new Object[0]) : PulsarFields.copy(v);
                rec.put(MSGS, msgs);
                rec.put(COUNT, msgs.length);
            } catch (Throwable e) {
                return source == Source.RESULT ? null : rec;
            }
            try {
                Object c = rec.get(CONSUMER);
                PulsarConsumer consumer = c != null ? dyn.as(PulsarConsumer.class, c) : null;
                String group = consumer != null ? consumer.getSubscription() : null;
                if (group != null) {
                    rec.put(MessagingMetrics.GROUP, group);
                }
            } catch (Throwable e) {
                // never into the application
            }
            try {
                PulsarMessage m = msgs.length > 0 ? PulsarFields.message(dyn, msgs[0]) : null;
                if (m != null) {
                    PulsarFields.topic(rec, m.getTopicName());
                    if (single) {
                        Object id = m.getMessageId();
                        if (id != null) {
                            rec.put(MSG_ID, id.toString());
                        }
                        int redelivery = m.getRedeliveryCount();
                        if (redelivery > 0) {
                            rec.put(REDELIVERY, redelivery);
                        }
                        if (contextHeaders) {
                            PulsarFields.contextHeaders(rec, m);
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /**
     * Adds the number of messages of the call ({@link PulsarFields#COUNT}, 1 when absent) to
     * {@code messaging.client.consumed.messages}, with the record's label fields.
     */
    static final class CountConsumed implements SpyProcessor {
        private final CounterMetric consumed;

        CountConsumed(CounterMetric consumed) {
            this.consumed = consumed;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object n = rec.get(COUNT);
                long count = n instanceof Integer ? (Integer) n : 1L;
                if (count > 0) {
                    consumed.add(count, PulsarFields.string(rec.get(MessagingMetrics.SYSTEM)),
                        PulsarFields.string(rec.get(MessagingMetrics.OPERATION)),
                        PulsarFields.string(rec.get(MessagingMetrics.DESTINATION)),
                        PulsarFields.string(rec.get(MessagingMetrics.GROUP)));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /**
     * Adds 1 to {@code messaging.pulsar.redelivered.messages} per message of {@link PulsarFields#MSGS} delivered
     * before (redelivery count above 0), with the message's own destination and the record's group.
     */
    static final class Redelivered implements SpyProcessor {
        private final Dyn dyn;
        private final CounterMetric redelivered;

        Redelivered(Dyn dyn, CounterMetric redelivered) {
            this.dyn = dyn;
            this.redelivered = redelivered;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object v = rec.get(MSGS);
                if (!(v instanceof Object[])) {
                    return rec;
                }
                String group = PulsarFields.string(rec.get(MessagingMetrics.GROUP));
                for (Object o : (Object[]) v) {
                    try {
                        PulsarMessage m = PulsarFields.message(dyn, o);
                        if (m != null && m.getRedeliveryCount() > 0) {
                            redelivered.add(1, PulsarFields.destination(m.getTopicName()), group);
                        }
                    } catch (Throwable e) {
                        // the next one
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /**
     * A negative acknowledgement ({@code CONSUMER}, {@code ARG}) in {@code messaging.pulsar.nacked.messages}: a
     * {@code Messages} (any {@code Iterable}) adds 1 per message with its destination, a {@code Message} 1 with its
     * destination, anything else (a {@code MessageId}) 1 without destination; the label group is the consumer's
     * subscription.
     */
    static final class Nack implements SpyProcessor {

        static final String MESSAGE = "org.apache.pulsar.client.api.Message";

        private final Dyn dyn;
        private final CounterMetric nacked;

        Nack(Dyn dyn, CounterMetric nacked) {
            this.dyn = dyn;
            this.nacked = nacked;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object arg = rec.get(ARG);
                if (arg == null) {
                    return rec;
                }
                Object c = rec.get(CONSUMER);
                PulsarConsumer consumer = c != null ? dyn.as(PulsarConsumer.class, c) : null;
                String group = consumer != null ? consumer.getSubscription() : null;
                if (arg instanceof Iterable) {
                    for (Object o : PulsarFields.copy(arg)) {
                        nacked.add(1, destination(o), group);
                    }
                } else if (PulsarFields.implementsInterface(arg.getClass(), MESSAGE)) {
                    nacked.add(1, destination(arg), group);
                } else {
                    nacked.add(1, null, group);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }

        private String destination(Object msg) {
            try {
                PulsarMessage m = PulsarFields.message(dyn, msg);
                return m != null ? PulsarFields.destination(m.getTopicName()) : null;
            } catch (Throwable e) {
                return null;
            }
        }
    }
}
