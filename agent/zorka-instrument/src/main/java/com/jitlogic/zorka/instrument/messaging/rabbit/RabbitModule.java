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
package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayList;
import java.util.List;

/**
 * RabbitMQ (Module {@code messaging/rabbit}, Probe Group {@code rabbit}): over AMQP 0-9-1 spring-rabbit's
 * {@code RabbitTemplate} publishes and listener containers ({@link SpringRabbitProbes}), its correlated publisher
 * confirms and returns ({@link SpringRabbitConfirmProbes}) and amqp-client's
 * {@code basicPublish} and {@code Consumer}s ({@link RabbitClientProbes}); over AMQP 1.0 the RabbitMQ AMQP 1.0 Java
 * client's publishes, outcomes and message handlers, spring-rabbitmq-client's included ({@link RabbitAmqp1Probes}).
 * Spans have {@code messaging.system=rabbitmq}, {@code network.protocol.name=amqp} and
 * {@code network.protocol.version} {@code 0.9.1} or {@code 1.0}; the metrics are the shared messaging metrics
 * ({@link MessagingMetrics}) and the confirm and return counters, declared on the group.
 *
 * <p>Tracing follows {@code tracer}, injection and extraction of trace context {@code tracer.dtrace}; the metrics
 * are recorded either way. Each Probe class of the group is registered here.</p>
 */
public class RabbitModule extends AgentModule {

    /** Probe Group of the RabbitMQ Probes ({@code rabbit.instrument}). */
    public static final String GROUP = "rabbit";

    /** Value of {@code messaging.system}. */
    static final String SYSTEM = "rabbitmq";

    /** Guard of every publish Probe: one Span per message, made by the outermost layer. */
    static final String GUARD_PUBLISH = "rabbit.publish";

    public RabbitModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ctx.config().obsolete("spring.amqp.rabbit", "RabbitMQ is Probe Group rabbit: use rabbit.instrument");
        ProbeGroup group = ctx.group(GROUP);
        MessagingMetrics mm = MessagingMetrics.declare(group.metrics());
        Chains chains = new Chains(ctx, tm.traceEnabled(), tm.traceEnabled() && tm.dtraceEnabled(),
            tm.dtraceInputFlags(), tm.minTraceTime());
        SpringRabbitProbes.register(ctx, group, mm, chains);
        SpringRabbitConfirmProbes.register(ctx, group, chains);
        RabbitClientProbes.register(ctx, group, mm, chains);
        RabbitAmqp1Probes.register(ctx, group, mm, chains);
        RabbitStreamProbes.register(ctx, group, mm, chains);
    }

    /** The chain parts the Probes of the group share, gated by the tracer settings. */
    static final class Chains {
        final ModuleContext ctx;
        final Spy spy;
        final Tracer tracer;
        final RabbitCarrier carrier;
        final boolean trace;
        final boolean dtrace;
        final int dtraceInputFlags;
        final long traceTime;

        Chains(ModuleContext ctx, boolean trace, boolean dtrace, int dtraceInputFlags, long traceTime) {
            this.ctx = ctx;
            this.spy = ctx.spy();
            this.tracer = ctx.tracer();
            this.carrier = new RabbitCarrier(ctx.dyn());
            this.trace = trace;
            this.dtrace = dtrace;
            this.dtraceInputFlags = dtraceInputFlags;
            this.traceTime = traceTime;
        }

        /** The processors given, without nulls, as one subchain. */
        SpyProcessor chain(SpyProcessor... ps) {
            List<SpyProcessor> l = new ArrayList<SpyProcessor>();
            for (SpyProcessor p : ps) {
                if (p != null) {
                    l.add(p);
                }
            }
            return spy.subchain(l.toArray(new SpyProcessor[0]));
        }

        /** Only with the tracer: the processors as one subchain; else null. */
        SpyProcessor traced(SpyProcessor... ps) {
            return trace ? chain(ps) : null;
        }

        /** The constant metric labels of an operation. */
        SpyProcessor labels(String operation) {
            return spy.subchain(spy.put(MessagingMetrics.SYSTEM, SYSTEM),
                spy.put(MessagingMetrics.OPERATION, operation));
        }

        /** Begins a messaging Span of the operation with the common attributes (AMQP 0-9-1). */
        SpyProcessor begin(String operation, boolean producer) {
            return begin(operation, producer, "0.9.1");
        }

        /** Begins a messaging Span of the operation with the common attributes, of the AMQP version given. */
        SpyProcessor begin(String operation, boolean producer, String protocolVersion) {
            return spy.subchain(
                tracer.begin(TraceTypes.MESSAGING, traceTime),
                producer
                    ? tracer.formatAttrs(ctx.agentAttrs(), "messaging.system", SYSTEM,
                        "messaging.operation.type", operation, "messaging.operation.name", operation,
                        "network.protocol.name", "amqp", "network.protocol.version", protocolVersion,
                        "span.kind", "PRODUCER")
                    : tracer.formatAttrs(ctx.agentAttrs(), "messaging.system", SYSTEM,
                        "messaging.operation.type", operation, "messaging.operation.name", operation,
                        "network.protocol.name", "amqp", "network.protocol.version", protocolVersion));
        }

        /** Destination attributes of the current Span (fields of {@link RabbitDestinations#into}). */
        SpyProcessor destinationAttrs() {
            return spy.subchain(
                tracer.attr("messaging.destination.name", RabbitFacts.DEST_NAME),
                tracer.attr("messaging.rabbitmq.destination.routing_key", RabbitFacts.RKEY_ATTR),
                tracer.attr("messaging.destination.temporary", RabbitFacts.DEST_TEMP),
                tracer.attr("messaging.destination.anonymous", RabbitFacts.DEST_ANON));
        }

        /** Message attributes of the current Span (fields of the {@link RabbitFacts} message processors). */
        SpyProcessor messageAttrs() {
            return spy.subchain(
                tracer.attr("messaging.message.id", RabbitFacts.MSG_ID),
                tracer.attr("messaging.message.conversation_id", RabbitFacts.CORR_ID),
                tracer.attr("messaging.message.body.size", RabbitFacts.BODY_SIZE));
        }

        /** Server attributes of the current Span (fields of {@link RabbitFacts#server}). */
        SpyProcessor serverAttrs() {
            return spy.subchain(
                tracer.attr("server.address", RabbitFacts.SERVER_ADDR),
                tracer.attr("server.port", RabbitFacts.SERVER_PORT));
        }

        /** The parent of a consumer root: the context headers of the carrier in {@code field}. */
        SpyProcessor parentFrom(String field) {
            return dtrace ? spy.subchain(RabbitCarrier.headersInto(carrier, field),
                tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER)) : null;
        }

        /**
         * The exception's class as {@code error.type} (record and Span), the Span marked as error; with the tracer
         * also the processors given.
         */
        SpyDefArg[] error(SpyProcessor... tracedExtras) {
            List<SpyDefArg> l = new ArrayList<SpyDefArg>();
            l.add(spy.fetchError("ERR"));
            l.add(spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"));
            if (trace) {
                l.add(tracer.attr("error.type", Spy.ERROR_TYPE));
                l.add(tracer.markError());
                for (SpyProcessor p : tracedExtras) {
                    l.add(p);
                }
            }
            return l.toArray(new SpyDefArg[0]);
        }
    }
}
