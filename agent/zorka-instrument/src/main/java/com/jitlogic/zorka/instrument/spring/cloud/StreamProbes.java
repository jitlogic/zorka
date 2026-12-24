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
package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

/**
 * Spring Cloud Stream (4.0.5 to 5.1.1): the binding name as the attribute {@code stream.binding.name} of Spans that
 * others begin. There is no Span and no metric of its own. Three Probes learn which object stands for which binding,
 * in a binder built on {@code AbstractMessageChannelBinder}:
 *
 * <ul>
 *   <li>{@code STREAM_BIND_CONSUMER}: the input channel of a consumer binding;</li>
 *   <li>{@code STREAM_BIND_PRODUCER} and {@code STREAM_SENDING_HANDLER}: the outbound handler of a producer binding.
 *       The handler is made inside {@code doBindProducer} and holds no name, so the name is kept for the thread while
 *       the method runs.</li>
 * </ul>
 *
 * <p>Two Probes look the object up for each message and set the attribute on the current Span:
 * {@code STREAM_CONSUME} where an inbound adapter sends into a bound input channel (the listener Span of the messaging
 * client), {@code STREAM_PRODUCE} where the outbound handler runs (Spring Integration's Span of that handler). The
 * producer side is registered when the group {@code integration} is on. That its Spans exist is not checked: without
 * the Module {@code spring/integration} the attribute lands on the Span that encloses the send
 * (docs/install/probes/cloud.md, Limits).</p>
 */
final class StreamProbes {

    private static final String ATTR = "stream.binding.name";

    private static final String BINDER = "org.springframework.cloud.stream.binder.AbstractMessageChannelBinder";
    private static final String SENDING_HANDLER = BINDER + "$SendingHandler";
    private static final String CONSUMER_PROPERTIES = "org.springframework.cloud.stream.binder.ConsumerProperties";
    private static final String PRODUCER_PROPERTIES = "org.springframework.cloud.stream.binder.ProducerProperties";
    private static final String CHANNEL_TYPE = "org.springframework.messaging.MessageChannel";
    private static final String MESSAGE_TYPE = "org.springframework.messaging.Message";
    private static final String STRING = "java.lang.String";

    private static final String THIS = "THIS";
    private static final String CHANNEL = "CHANNEL";
    private static final String PROPS = "PROPS";
    private static final String NAME = "NAME";
    /** Record field: the name in the thread's slot before this call of {@code doBindProducer}. */
    private static final String PREVIOUS = "PREV";

    private final Spy spy;
    private final Dyn dyn;
    private final Tracer tracer;
    private final StreamBindings bindings;
    /** Binding name of the {@code doBindProducer} call the thread is in. */
    private final ThreadLocal<String> producing = new ThreadLocal<String>();

    StreamProbes(ModuleContext ctx) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.tracer = ctx.tracer();
        this.bindings = new StreamBindings(ctx.log());
    }

    /**
     * @param producers whether to register the producer side: the group {@code integration} is on (see
     *                  docs/install/probes/cloud.md, Limits)
     */
    void register(ProbeGroup group, boolean producers) {
        // the argument types leave out the bridge methods javac adds to the binder
        group.add(spy.instrument("STREAM_BIND_CONSUMER")
                .include(spy.byMethod(0, BINDER, "doBindConsumer", null, STRING, STRING, CHANNEL_TYPE,
                    CONSUMER_PROPERTIES, Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(CHANNEL, 3), spy.fetchArg(PROPS, 4), boundConsumer()),
            spy.instrument("STREAM_CONSUME")
                .include(spy.byMethod(0, "org.springframework.integration.endpoint.MessageProducerSupport",
                    "sendMessage", null, MESSAGE_TYPE, Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(THIS, 0), consumed(), tracer.attr(ATTR, NAME)));
        if (producers) {
            group.add(spy.instrument("STREAM_BIND_PRODUCER")
                    .include(spy.byMethod(0, BINDER, "doBindProducer", null, STRING, CHANNEL_TYPE,
                        PRODUCER_PROPERTIES, Spy.SM_NOARGS))
                    .onEnter(spy.fetchArg(PROPS, 3), bindingProducer())
                    .onReturn(producerBound())
                    .onError(producerBound()),
                spy.instrument("STREAM_SENDING_HANDLER")
                    .include(spy.byMethod(0, SENDING_HANDLER, "<init>", null))
                    .onReturn(spy.fetchArg(THIS, 0), handlerMade()),
                spy.instrument("STREAM_PRODUCE")
                    .include(spy.byMethod(0, SENDING_HANDLER, "handleMessageInternal", null, MESSAGE_TYPE,
                        Spy.SM_NOARGS))
                    .onEnter(spy.fetchArg(THIS, 0), produced(), tracer.attr(ATTR, NAME)));
        }
    }

    private SpyProcessor boundConsumer() {
        return rec -> {
            bindings.put(rec.get(CHANNEL), bindingName(rec.get(PROPS)));
            return rec;
        };
    }

    private SpyProcessor bindingProducer() {
        return rec -> {
            rec.put(PREVIOUS, producing.get());
            slot(bindingName(rec.get(PROPS)));
            return rec;
        };
    }

    private SpyProcessor producerBound() {
        return rec -> {
            slot((String) rec.get(PREVIOUS));
            return rec;
        };
    }

    private SpyProcessor handlerMade() {
        return rec -> {
            bindings.put(rec.get(THIS), producing.get());
            return rec;
        };
    }

    /** {@code NAME} of the input channel the adapter in {@code THIS} sends into; stops the chain without one. */
    private SpyProcessor consumed() {
        return rec -> {
            if (bindings.isEmpty() || !tracer.inTrace()) {
                return null;
            }
            Object channel = null;
            try {
                StreamEndpointView endpoint = dyn.as(StreamEndpointView.class, rec.get(THIS));
                channel = endpoint != null ? endpoint.getOutputChannel() : null;
            } catch (Throwable e) {
                // never into the application
            }
            String name = bindings.get(channel);
            if (name == null) {
                return null;
            }
            rec.put(NAME, name);
            return rec;
        };
    }

    /** {@code NAME} of the handler in {@code THIS}; stops the chain without one. */
    private SpyProcessor produced() {
        return rec -> {
            String name = tracer.inTrace() ? bindings.get(rec.get(THIS)) : null;
            if (name == null) {
                return null;
            }
            rec.put(NAME, name);
            return rec;
        };
    }

    private void slot(String name) {
        if (name != null) {
            producing.set(name);
        } else {
            producing.remove();
        }
    }

    /** @return the binding name of the properties, or null when it cannot be read; may be empty */
    private String bindingName(Object properties) {
        try {
            StreamPropertiesView view = dyn.as(StreamPropertiesView.class, properties);
            Object name = view != null ? view.getBindingName() : null;
            return name instanceof String ? (String) name : null;
        } catch (Throwable e) {
            // never into the application
            return null;
        }
    }
}
