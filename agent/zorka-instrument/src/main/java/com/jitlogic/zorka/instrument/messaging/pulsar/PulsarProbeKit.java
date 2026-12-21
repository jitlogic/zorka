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
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ARG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.CONSUMER;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.COUNT;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ERR;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSGS;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSG_ID;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.PARTITION;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.REDELIVERY;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.SYSTEM;

/**
 * What the Probes of {@code messaging/pulsar} share: the context, the metrics, the switches and the consumer-side
 * chains (listener roots of the client and of Spring Pulsar, both namespaces).
 */
final class PulsarProbeKit {

    /** Re-entry guard of the listener Probes: a nested {@code received} of the same thread is one trace. */
    static final String GUARD_PROCESS = "pulsar.process";
    static final String GUARD_RECEIVE = "pulsar.receive";
    static final String GUARD_NACK = "pulsar.nack";

    static final String CONSUMER_TYPE = "org.apache.pulsar.client.api.Consumer";
    static final String MESSAGE_TYPE = "org.apache.pulsar.client.api.Message";
    static final String MESSAGE_LISTENER = "org.apache.pulsar.client.api.MessageListener";

    final ModuleContext ctx;
    final Spy spy;
    final Tracer tracer;
    final Dyn dyn;
    final MessagingMetrics metrics;
    final CounterMetric nacked;
    final CounterMetric redelivered;
    /** Spans (tracer on). */
    final boolean trace;
    /** Trace context propagation (tracer and distributed tracing on). */
    final boolean dtrace;
    final int dtraceInputFlags;
    final long traceTime;
    final PulsarCarrier consumerCarrier;

    PulsarProbeKit(ModuleContext ctx, MessagingMetrics metrics, CounterMetric nacked, CounterMetric redelivered,
                   boolean trace, boolean dtrace, int dtraceInputFlags, long traceTime) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.metrics = metrics;
        this.nacked = nacked;
        this.redelivered = redelivered;
        this.trace = trace;
        this.dtrace = dtrace;
        this.dtraceInputFlags = dtraceInputFlags;
        this.traceTime = traceTime;
        this.consumerCarrier = PulsarCarrier.consumer(dyn);
    }

    /** The constant metric labels of an operation; with the tracer also a Span of it with the common attributes. */
    SpyProcessor begin(String operation) {
        return spy.subchain(
            trace ? tracer.begin(TraceTypes.MESSAGING, traceTime) : null,
            trace ? tracer.formatAttrs(ctx.agentAttrs(), "messaging.system", SYSTEM,
                "messaging.operation.type", operation, "messaging.operation.name", operation) : null,
            spy.put(MessagingMetrics.SYSTEM, SYSTEM),
            spy.put(MessagingMetrics.OPERATION, operation));
    }

    /** The consumer attributes of the current Span from the record ({@link PulsarProcessors.ConsumerFields}). */
    SpyProcessor consumerAttrs() {
        return trace ? spy.subchain(
            tracer.attr("messaging.destination.name", MessagingMetrics.DESTINATION),
            tracer.attr(PulsarFields.ATTR_PARTITION, PARTITION),
            tracer.attr("messaging.consumer.group.name", MessagingMetrics.GROUP),
            tracer.attr("messaging.message.id", MSG_ID),
            tracer.attr(PulsarFields.ATTR_REDELIVERY, REDELIVERY)) : null;
    }

    /** The exception's class as {@code error.type} of the record and, with the tracer, of the current Span. */
    SpyProcessor[] errorChain() {
        return new SpyProcessor[]{
            spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"),
            trace ? tracer.attr("error.type", Spy.ERROR_TYPE) : null,
            trace ? tracer.markError() : null};
    }

    /**
     * A listener Probe: a {@code process} root per call (one message) or per batch (a {@code List}), guard
     * {@link #GUARD_PROCESS}. A single message's root continues the trace context among its properties; a batch root
     * has no parent and a link per message. Without the tracer only the metrics.
     */
    SpyDefinition listener(String name, boolean batch, SpyMatcher... matchers) {
        PulsarProcessors.Source source = batch ? PulsarProcessors.Source.BATCH : PulsarProcessors.Source.MESSAGE;
        return spy.instrument(name)
            .include(matchers)
            .guard(GUARD_PROCESS)
            .onEnter(spy.fetchArg(CONSUMER, 1), spy.fetchArg(batch ? ARG : MSG, 2),
                begin("process"),
                new PulsarProcessors.ConsumerFields(dyn, source, dtrace && !batch),
                consumerAttrs(),
                trace && batch ? tracer.attr(PulsarFields.ATTR_BATCH_COUNT, COUNT) : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                trace && batch ? tracer.linkFrom(MSGS, consumerCarrier) : null,
                new PulsarProcessors.Redelivered(dyn, redelivered))
            .onError(spy.fetchError(ERR), spy.subchain(errorChain()))
            .onSubmit(metrics.processStats(spy, "T"), new PulsarProcessors.CountConsumed(metrics.consumed()));
    }
}
