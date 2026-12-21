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
package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DELIVERY;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.LINK;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.THIS;

/**
 * The Spring AMQP client Probe of {@code messaging/amqp}: {@code SPRING_AMQP_CLIENT_LISTENER} on
 * {@code AmqpMessageListenerContainer.doInvokeListener(Delivery, Runnable)} (guard {@code amqp.listener}) makes every
 * listener delivery a {@code process} root (the container pulls outside any trace). Its parent is the trace context
 * of the message when the delivery is decoded on this path anyway: the container's listener is no
 * {@code ProtonDeliveryListener} (Spring decodes it), or it is Spring's {@code AmqpMessagingListenerAdapter} of
 * {@code @AmqpListener} (which decodes it first thing); the agent then reads the same cached message. Other
 * {@code ProtonDeliveryListener}s may read the delivery as a stream: the agent never decodes it, and the root has no
 * parent.
 */
final class SpringAmqpClientProbes {

    static final String GUARD_LISTENER = "amqp.listener";

    private static final String CONTAINER = "org.springframework.amqp.client.listener.AmqpMessageListenerContainer";
    private static final String DELIVERY_TYPE = "org.apache.qpid.protonj2.client.Delivery";

    private SpringAmqpClientProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics metrics, boolean dtrace,
                         int dtraceInputFlags, long traceTime) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();

        group.add(
            spy.instrument("SPRING_AMQP_CLIENT_LISTENER")
                .include(spy.byMethod(0, CONTAINER, "doInvokeListener", "void", DELIVERY_TYPE, "java.lang.Runnable"))
                .guard(GUARD_LISTENER)
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(DELIVERY, 1),
                    ProtonJ2Probes.begin(ctx, "process", traceTime),
                    new Receiver(dyn),
                    new AmqpFields.Target(dyn, LINK, null, false),
                    ProtonJ2Probes.destinationAttrs(spy, tracer),
                    dtrace ? new ParentContext(dyn, new ProtonCarrier(dyn)) : null,
                    dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null)
                .onError(ProtonJ2Probes.errorChain(spy, tracer))
                .onSubmit(metrics.processStats(spy, "T"), metrics.countConsumed(spy)));
    }

    /** The delivery's receiver into {@link AmqpFields#LINK}. */
    static final class Receiver implements SpyProcessor {
        private final Dyn dyn;

        Receiver(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object d = rec.get(DELIVERY);
                Object link = d != null ? dyn.call(d, "receiver") : null;
                if (link != null) {
                    rec.put(LINK, link);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /**
     * Copies the trace context headers of the delivery's message into the record, when the container's listener
     * decodes the delivery on this path anyway (Decision 1 of the AMQP Issue); never decodes one a
     * {@code ProtonDeliveryListener} may read as a stream. Decoding errors are swallowed.
     */
    static final class ParentContext implements SpyProcessor {

        static final String PROTON_DELIVERY_LISTENER =
            "org.springframework.amqp.client.listener.ProtonDeliveryListener";
        static final String ADAPTER = "org.springframework.amqp.client.listener.AmqpMessagingListenerAdapter";

        private final Dyn dyn;
        private final ProtonCarrier carrier;

        ParentContext(Dyn dyn, ProtonCarrier carrier) {
            this.dyn = dyn;
            this.carrier = carrier;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object listener = dyn.field(rec.get(THIS), "messageListener");
                Object delivery = rec.get(DELIVERY);
                if (listener == null || delivery == null || !decodes(listener.getClass())) {
                    return rec;
                }
                Object msg = dyn.callOrThrow(delivery, "message");
                if (msg != null) {
                    for (String name : Tracer.CTX_HEADERS) {
                        String v = carrier.get(msg, name);
                        if (v != null) {
                            rec.put(name, v);
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }

        /** True when Spring decodes the delivery for this listener class (by type names, no class loading). */
        static boolean decodes(Class<?> listener) {
            return !hasType(listener, PROTON_DELIVERY_LISTENER) || hasType(listener, ADAPTER);
        }

        private static boolean hasType(Class<?> c, String name) {
            for (Class<?> k = c; k != null; k = k.getSuperclass()) {
                if (name.equals(k.getName()) || hasInterface(k, name)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasInterface(Class<?> c, String name) {
            for (Class<?> i : c.getInterfaces()) {
                if (name.equals(i.getName()) || hasInterface(i, name)) {
                    return true;
                }
            }
            return false;
        }
    }
}
