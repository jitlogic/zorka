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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

/**
 * Apache Pulsar clients (Module {@code messaging/pulsar}, Probe Group {@code pulsar}): pulsar-client sends (an Async
 * Span per message, from {@code ProducerImpl.sendAsync} to the client's completion), listeners, receives inside traces
 * and negative acknowledgements ({@link PulsarClientProbes}), and Spring Pulsar listeners of spring-pulsar and of its
 * Apache successor ({@link SpringPulsarProbes}). Spans have {@code messaging.system=pulsar}; the metrics are the
 * shared messaging metrics ({@link MessagingMetrics}) and the counters {@code messaging.pulsar.nacked.messages} and
 * {@code messaging.pulsar.redelivered.messages}, all declared on the group.
 *
 * <p>With {@code tracer = no} only the listener Probes (metrics, no Span) and {@code PULSAR_NACK} are registered: the
 * send metrics need the Async Span, a receive Span a trace.</p>
 */
public class PulsarModule extends AgentModule {

    /** Probe Group of the Pulsar Probes. */
    public static final String GROUP = "pulsar";

    public PulsarModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        MessagingMetrics metrics = MessagingMetrics.declare(group.metrics());
        CounterMetric nacked = group.metrics().counter("messaging.pulsar.nacked.messages", "{message}",
            "messaging.pulsar.nacked", MessagingMetrics.DESTINATION, MessagingMetrics.GROUP);
        CounterMetric redelivered = group.metrics().counter("messaging.pulsar.redelivered.messages", "{message}",
            "messaging.pulsar.redelivered", MessagingMetrics.DESTINATION, MessagingMetrics.GROUP);
        boolean trace = tm.traceEnabled();
        PulsarProbeKit kit = new PulsarProbeKit(ctx, metrics, nacked, redelivered, trace,
            trace && tm.dtraceEnabled(), tm.dtraceInputFlags(), tm.minTraceTime());
        new PulsarClientProbes(kit).register(group);
        new SpringPulsarProbes(kit).register(group);
    }
}
