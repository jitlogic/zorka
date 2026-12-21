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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

/**
 * AMQP 1.0 clients (Module {@code messaging/amqp}, Probe Group {@code amqp}): Qpid ProtonJ2 sends, their settlement,
 * pull receives and dispositions ({@link ProtonJ2Probes}), and Spring AMQP client listener deliveries
 * ({@link SpringAmqpClientProbes}). Spans have {@code messaging.system=amqp}; the metrics are the shared messaging
 * metrics ({@link MessagingMetrics}) declared on the group.
 *
 * <p>Needs the tracer: with {@code tracer = no} no Probe is registered and no metric declared (the settle Span, the
 * sent count and the consumer's parent have no basis without it).</p>
 */
public class AmqpModule extends AgentModule {

    /** Probe Group of the AMQP 1.0 client Probes. */
    public static final String GROUP = "amqp";

    /** Value of {@code messaging.system} (zorka's own: OpenTelemetry has no AMQP 1.0 value). */
    static final String SYSTEM = "amqp";

    public AmqpModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("AMQP 1.0 Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        MessagingMetrics metrics = MessagingMetrics.declare(group.metrics());
        ProtonJ2Probes.register(ctx, group, metrics, tm.dtraceEnabled(), tm.minTraceTime());
        SpringAmqpClientProbes.register(ctx, group, metrics, tm.dtraceEnabled(), tm.dtraceInputFlags(),
            tm.minTraceTime());
    }
}
