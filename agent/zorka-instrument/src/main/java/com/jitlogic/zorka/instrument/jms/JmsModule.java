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
package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;


/**
 * JMS clients of {@code javax.jms} and {@code jakarta.jms} (Module {@code jms}, Probe Group {@code jms}). Every Probe
 * exists once per namespace ({@code JAVAX_JMS_*}, {@code JAKARTA_JMS_*}), built by the same code, and matches any
 * class that has the API interface anywhere in its hierarchy:
 * <ul>
 *   <li>{@code SEND}, {@code SEND_TO}, {@code PRODUCER_SEND} (guard {@code jms.send}): {@code MessageProducer.send},
 *       {@code QueueSender.send}, {@code TopicPublisher.publish} and {@code JMSProducer.send(Destination, Message)};
 *       one {@code send} Span per message (the outermost call), the trace context written into the message.</li>
 *   <li>{@code LISTENER} and the namespace-free {@code SPRING_JMS_SESSION_LISTENER} (guard {@code jms.process}):
 *       {@code MessageListener.onMessage(Message)} and Spring's {@code SessionAwareMessageListener.onMessage}; one
 *       {@code process} trace per delivered message, parented to the message's context.</li>
 *   <li>{@code RECEIVE} (guard {@code jms.receive}): {@code MessageConsumer.receive*} returning a {@code Message},
 *       only inside a trace: a child {@code receive} Span with the message's context as a link; a receive that
 *       returns null leaves no Span and counts nothing.</li>
 * </ul>
 * Metrics: the shared messaging metrics ({@link MessagingMetrics}) of the group. Required by {@code servers/wls} and
 * {@code servers/glassfish}.
 */
public class JmsModule extends AgentModule {

    /** Probe Group of the JMS Probes. */
    public static final String GROUP = "jms";

    private static final String SYSTEM = "jms";
    private static final String[] NAMESPACES = {"javax", "jakarta"};
    private static final String SPRING_LISTENER = "org.springframework.jms.listener.SessionAwareMessageListener";

    /** Keys that no longer have an effect: the group key {@code jms.instrument} replaces them. */
    private static final String[] OBSOLETE = {"jms", "jms.generic", "jms.trace", "jms.trace.time", "jms.trace.comms",
        "jms.stats"};

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final MessagingMetrics messaging;
    private final JmsCarrier carrier;
    private final boolean trace;
    private final boolean dtrace;
    private final int dtraceInputFlags;
    private final long traceTime;

    private final SpyProcessor fetchAttrs;
    private final SpyProcessor fetchAttrsSend;
    private final SpyProcessor fetchText;
    private final SpyProcessor fetchMap;
    private final SpyProcessor fetchProps;

    public JmsModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        spy = ctx.spy();
        tracer = ctx.tracer();
        dyn = ctx.dyn();
        group = ctx.group(GROUP);
        carrier = new JmsCarrier(dyn);

        for (String key : OBSOLETE) {
            cfg.obsolete(key, "use " + GROUP + ".instrument");
        }
        cfg.obsolete("jms.stats.mbean", "statistics are the metrics messaging.process.duration and "
            + "messaging.client.operation.duration (Zabbix families messaging.process and messaging.client)");
        messaging = MessagingMetrics.declare(group.metrics());

        trace = tm.traceEnabled();
        dtrace = trace && tm.dtraceEnabled();
        dtraceInputFlags = tm.dtraceInputFlags();
        traceTime = tm.minTraceTime();

        ZabbixModule.tagMetadata(ctx, "JMS");

        boolean fetchAll = cfg.bool("jms.fetch.all", false);
        boolean fetchAttrsOn = cfg.bool("jms.fetch.attrs", true);
        boolean fetchTextOn = cfg.bool("jms.fetch.text", fetchAll);
        boolean fetchMapOn = cfg.bool("jms.fetch.map", fetchAll);
        String mapPrefix = cfg.string("jms.fetch.map.prefix", "messaging.jms.message.map.");
        boolean fetchPropsOn = cfg.bool("jms.fetch.props", fetchAll);
        String propPrefix = cfg.string("jms.fetch.props.prefix", "messaging.jms.message.property.");

        fetchAttrs = fetchAttrsOn ? fetchAttrs(true) : null;
        fetchAttrsSend = fetchAttrsOn ? fetchAttrs(false) : null;

        fetchText = fetchTextOn ? spy.subchain(
            spy.get("TEXT", "MSG", "text"), tracer.attr("messaging.message.body", "TEXT")
        ) : null;

        // Skips the rest of the chain for messages that are not map messages (they have no mapNames).
        fetchMap = fetchMapOn ? spy.subchain(
            spy.get("MAP_NAMES", "MSG", "mapNames"),
            spy.vcmp("MAP_NAMES", "!=", null),
            tracer.copyAttrs(AttrCopy.named("mapNames", "getObject", "MSG").prefix(mapPrefix))
        ) : null;

        fetchProps = fetchPropsOn
            ? tracer.copyAttrs(AttrCopy.named("propertyNames", "getObjectProperty", "MSG").prefix(propPrefix)
                .exclude(JmsCarrier.contextProperties()))
            : null;

        for (String ns : NAMESPACES) {
            String p = ns + ".jms.";
            String name = ns.toUpperCase() + "_JMS_";
            group.add(
                send(name + "SEND", 0, 1, false,
                    spy.byAnyInterfaceAndMethod(0, p + "MessageProducer", "send", "void", p + "Message"),
                    spy.byAnyInterfaceAndMethod(0, p + "TopicPublisher", "publish", "void", p + "Message")),
                send(name + "SEND_TO", 1, 2, false,
                    spy.byAnyInterfaceAndMethod(0, p + "MessageProducer", "send", "void",
                        p + "Destination", p + "Message"),
                    spy.byAnyInterfaceAndMethod(0, p + "QueueSender", "send", "void", p + "Queue", p + "Message"),
                    spy.byAnyInterfaceAndMethod(0, p + "TopicPublisher", "publish", "void",
                        p + "Topic", p + "Message")),
                send(name + "PRODUCER_SEND", 1, 2, true,
                    spy.byAnyInterfaceAndMethod(0, p + "JMSProducer", "send", null,
                        p + "Destination", p + "Message", Spy.SM_NOARGS)),
                process(name + "LISTENER",
                    spy.byAnyInterfaceAndMethod(0, p + "MessageListener", "onMessage", "void",
                        p + "Message", Spy.SM_NOARGS)),
                receive(name + "RECEIVE",
                    spy.byAnyInterfaceAndMethod(0, p + "MessageConsumer", "~receive.*", p + "Message")));
        }
        // onMessage(Message, Session) of both namespaces (Spring 5: javax, 6 and 7: jakarta); not the adapters'
        // onMessage(Message), which LISTENER has
        group.add(process("SPRING_JMS_SESSION_LISTENER",
            spy.byAnyInterfaceAndMethod(0, SPRING_LISTENER, "onMessage", "void",
                "javax.jms.Message", "javax.jms.Session", Spy.SM_NOARGS),
            spy.byAnyInterfaceAndMethod(0, SPRING_LISTENER, "onMessage", "void",
                "jakarta.jms.Message", "jakarta.jms.Session", Spy.SM_NOARGS)));
    }

    /**
     * A send Probe.
     *
     * @param destArg  argument index of the destination; 0: the producer's {@code getDestination()}
     * @param msgArg   argument index of the message
     * @param producer true for {@code JMSProducer.send}: its own properties are part of the carrier
     */
    private SpyDefinition send(String name, int destArg, int msgArg, boolean producer, SpyMatcher... matchers) {
        return spy.instrument(name).guard("jms.send")
            .onEnter(args(
                spy.fetchArg("THIS", 0), spy.fetchArg("MSG", msgArg),
                destArg > 0 ? spy.fetchArg("DEST", destArg) : producerDestination(),
                labels("send"), JmsDestinations.into(dyn, "DEST"),
                trace ? chain(begin("send"), destAttrs(),
                    dtrace ? JmsCarrier.carrierInto("CARRIER", producer ? "THIS" : null, "MSG") : null,
                    dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, "CARRIER", carrier) : null,
                    fetchAttrsSend, fetchText, fetchMap, fetchProps) : null))
            .onReturn(args(trace ? messageId() : null))
            .onError(error())
            .onSubmit(messaging.operationStats(spy, "T"), messaging.countSent(spy))
            .include(matchers);
    }

    /** A listener Probe: the {@code process} trace of a delivered message ({@code MSG} is argument 1). */
    private SpyDefinition process(String name, SpyMatcher... matchers) {
        return spy.instrument(name).guard("jms.process")
            .onEnter(args(
                spy.fetchArg("MSG", 1), labels("process"), messageDestination(), JmsDestinations.into(dyn, "DEST"),
                trace ? chain(begin("process"),
                    dtrace ? JmsCarrier.headersInto(dyn, "MSG") : null,
                    dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                    destAttrs(), delivery(), fetchAttrs, fetchText, fetchMap, fetchProps) : null))
            .onError(error())
            .onSubmit(messaging.processStats(spy, "T"), messaging.countConsumed(spy))
            .include(matchers);
    }

    /**
     * A receive Probe: only inside a trace (else the entry drops the record and nothing runs at exit); a null
     * result drops the Span and the record.
     */
    private SpyDefinition receive(String name, SpyMatcher... matchers) {
        return spy.instrument(name).guard("jms.receive")
            .onEnter(args(tracer.ifInTrace(), spy.fetchArg("THIS", 0), labels("receive"),
                trace ? chain(begin("receive"), dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null)
                    : null))
            .onReturn(args(spy.fetchRetVal("MSG"),
                emptyReceive(), tracer.filterBy("EMPTY", null, Collections.emptySet(),
                    Collections.singleton(Boolean.TRUE), Collections.emptySet()),
                received(),
                messageDestination(), consumerDestination(), JmsDestinations.into(dyn, "DEST"),
                trace ? chain(destAttrs(), dtrace ? tracer.linkFrom("RECEIVED", carrier) : null,
                    delivery(), fetchAttrs, fetchText, fetchMap, fetchProps) : null))
            .onError(error())
            .onSubmit(messaging.operationStats(spy, "T"),
                spy.subchain(received(), messaging.countConsumed(spy)))
            .include(matchers);
    }

    /** Begins the Span of a messaging operation: Trace Type, technology and operation, agent attributes. */
    private SpyProcessor begin(String op) {
        return spy.subchain(
            tracer.begin(TraceTypes.MESSAGING, traceTime),
            tracer.formatAttrs(ctx.agentAttrs(),
                "messaging.system", SYSTEM, "messaging.operation.type", op, "messaging.operation.name", op));
    }

    /** The constant metric labels. */
    private SpyProcessor labels(String op) {
        return spy.subchain(spy.put(MessagingMetrics.SYSTEM, SYSTEM), spy.put(MessagingMetrics.OPERATION, op));
    }

    /** {@code error.type} (record and Span) and the error marks. */
    private SpyDefArg[] error() {
        return args(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"), spy.markError(),
            trace ? chain(tracer.attr("error.type", Spy.ERROR_TYPE), tracer.markError()) : null);
    }

    /** {@code DEST} from the producer in {@code THIS} ({@code getDestination()}). */
    private SpyProcessor producerDestination() {
        return rec -> {
            try {
                Object p = rec.get("THIS");
                if (p != null) {
                    rec.put("DEST", dyn.as(JmsProducerView.class, p).getDestination());
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code DEST} from the message in {@code MSG} ({@code getJMSDestination()}). */
    private SpyProcessor messageDestination() {
        return rec -> {
            try {
                JmsMessage m = dyn.as(JmsMessage.class, rec.get("MSG"));
                if (m != null) {
                    rec.put("DEST", m.getJMSDestination());
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Replaces a {@code DEST} that is not temporary with the consumer's ({@code THIS}) own destination
     * ({@code QueueReceiver.getQueue()}, {@code TopicSubscriber.getTopic()}) when that one is temporary: Artemis
     * rebuilds a received reply's {@code JMSDestination} from its address as a plain queue.
     */
    private SpyProcessor consumerDestination() {
        return rec -> {
            try {
                Object c = rec.get("THIS");
                if (c != null && (JmsDestinations.kind(rec.get("DEST")) & JmsDestinations.TEMPORARY) == 0) {
                    Object d = dyn.as(JmsQueueReceiverView.class, c).getQueue();
                    if (d == null) {
                        d = dyn.as(JmsTopicSubscriberView.class, c).getTopic();
                    }
                    if ((JmsDestinations.kind(d) & JmsDestinations.TEMPORARY) != 0) {
                        rec.put("DEST", d);
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code EMPTY} when a receive returned no message. */
    private static SpyProcessor emptyReceive() {
        return rec -> {
            if (rec.get("MSG") == null) {
                rec.put("EMPTY", Boolean.TRUE);
            }
            return rec;
        };
    }

    /**
     * Stops the chain when {@code MSG} is null (compared by identity: never calls the application's
     * {@code equals}); else puts it into {@code RECEIVED} for {@code linkFrom}, which would iterate a collection.
     */
    private static SpyProcessor received() {
        return rec -> {
            Object msg = rec.get("MSG");
            if (msg == null) {
                return null;
            }
            if (!(msg instanceof java.util.Collection) && !(msg instanceof Object[])) {
                rec.put("RECEIVED", msg);
            }
            return rec;
        };
    }

    /** The destination attributes of the Span ({@code messaging.destination.temporary} only when true). */
    private SpyProcessor destAttrs() {
        return rec -> {
            try {
                Object name = rec.get(JmsDestinations.DEST_NAME);
                if (name != null) {
                    tracer.newAttr("messaging.destination.name", name.toString());
                }
                if (Boolean.TRUE.equals(rec.get(JmsDestinations.DEST_TEMP))) {
                    tracer.newAttr("messaging.destination.temporary", Boolean.TRUE);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code messaging.jms.message.redelivered} and, when present, {@code messaging.jms.message.delivery_count}. */
    private SpyProcessor delivery() {
        return rec -> {
            try {
                JmsMessage m = dyn.as(JmsMessage.class, rec.get("MSG"));
                if (m != null) {
                    tracer.newAttr("messaging.jms.message.redelivered", m.getJMSRedelivered());
                    Object count = m.getObjectProperty("JMSXDeliveryCount");
                    if (count instanceof Number) {
                        tracer.newAttr("messaging.jms.message.delivery_count", ((Number) count).longValue());
                    } else if (count != null) {
                        tracer.newAttr("messaging.jms.message.delivery_count", count.toString());
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code messaging.message.id} of a sent message: the provider sets it during the send. */
    private SpyProcessor messageId() {
        return rec -> {
            try {
                JmsMessage m = dyn.as(JmsMessage.class, rec.get("MSG"));
                String id = m != null ? m.getJMSMessageID() : null;
                if (id != null) {
                    tracer.newAttr("messaging.message.id", id);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code jms.fetch.attrs}: the message headers ({@code messaging.message.id} only on the consumer side). */
    private SpyProcessor fetchAttrs(boolean withId) {
        return chain(
            withId ? spy.get("ID", "MSG", "JMSMessageID") : null,
            withId ? tracer.attr("messaging.message.id", "ID") : null,
            spy.get("TSTAMP", "MSG", "JMSTimestamp"), spy.strClock("TSTAMP", "TSTAMP"),
            tracer.attr("messaging.jms.message.timestamp", "TSTAMP"),
            spy.get("CORRELATION", "MSG", "JMSCorrelationID"),
            tracer.attr("messaging.message.conversation_id", "CORRELATION"),
            spy.get("PERSIST", "MSG", "JMSDeliveryMode"),
            tracer.attr("messaging.jms.message.delivery_mode", "PERSIST"),
            spy.get("JMSTYPE", "MSG", "JMSType"), tracer.attr("messaging.jms.message.type", "JMSTYPE"),
            spy.get("PRIORITY", "MSG", "JMSPriority"), tracer.attr("messaging.jms.message.priority", "PRIORITY"),
            spy.get("EXPIRATION", "MSG", "JMSExpiration"),
            tracer.attr("messaging.jms.message.expiration", "EXPIRATION"));
    }

    /** {@code spy.subchain} of the processors that are not null. */
    private SpyProcessor chain(SpyProcessor... processors) {
        List<SpyProcessor> ps = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : processors) {
            if (p != null) {
                ps.add(p);
            }
        }
        return spy.subchain(ps.toArray(new SpyProcessor[0]));
    }

    /** Stage arguments without nulls; arrays of them are flattened. */
    private static SpyDefArg[] args(Object... parts) {
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        for (Object p : parts) {
            if (p instanceof SpyDefArg[]) {
                Collections.addAll(ret, (SpyDefArg[]) p);
            } else if (p != null) {
                ret.add((SpyDefArg) p);
            }
        }
        return ret.toArray(new SpyDefArg[0]);
    }
}
