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
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;


/**
 * Generic JMS monitoring (Module {@code jms}): listeners ({@code JAVAX_JMS_LISTENER}), producers
 * ({@code JAVAX_JMS_PRODUCER1}, {@code JAVAX_JMS_PRODUCER2}) and consumers ({@code JAVAX_JMX_CONSUMER}) of
 * {@code javax.jms} messages, with message attributes, text, map and properties as options. Required by
 * {@code servers/wls} and {@code servers/glassfish}.
 */
public class JmsModule extends AgentModule {

    private static final String SYSTEM = "jms";

    private final boolean trace;
    private final long traceTime;
    private final boolean traceComms;
    private final boolean stats;
    private final CallMetric processMetric;
    private final CallMetric clientMetric;
    private final boolean dtrace;
    private final int dtraceInputFlags;

    private final SpyProcessor fetchAttrs;
    private final SpyProcessor fetchText;
    private final SpyProcessor fetchMap;
    private final SpyProcessor fetchProps;

    public JmsModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        boolean jms = cfg.bool("jms", true);
        boolean generic = cfg.bool("jms.generic", true);
        stats = cfg.bool("jms.stats", true);
        cfg.obsolete("jms.stats.mbean", "statistics are the metrics messaging.process.duration and "
            + "messaging.client.operation.duration (Zabbix families messaging.process and messaging.client)");
        // The same declarations as of the other messaging Modules: the metric is shared
        processMetric = stats ? ctx.metrics().call("messaging.process.duration", "s", "messaging.process",
            "messaging.system", "messaging.operation.name") : null;
        clientMetric = stats ? ctx.metrics().call("messaging.client.operation.duration", "s", "messaging.client",
            "messaging.system", "messaging.operation.name") : null;

        boolean fetchAll = cfg.bool("jms.fetch.all", false);
        boolean fetchAttrsOn = cfg.bool("jms.fetch.attrs", jms);
        boolean fetchTextOn = cfg.bool("jms.fetch.text", fetchAll);
        boolean fetchMapOn = cfg.bool("jms.fetch.map", fetchAll);
        String mapPrefix = cfg.string("jms.fetch.map.prefix", "messaging.jms.message.map.");
        boolean fetchPropsOn = cfg.bool("jms.fetch.props", fetchAll);
        String propPrefix = cfg.string("jms.fetch.props.prefix", "messaging.jms.message.property.");

        trace = cfg.bool("jms.trace", tm.traceEnabled());
        traceTime = cfg.longValue("jms.trace.time", tm.minTraceTime());
        traceComms = cfg.bool("jms.trace.comms", false);

        dtrace = trace && tm.dtraceEnabled();
        dtraceInputFlags = tm.dtraceInputFlags();

        ZabbixModule.tagMetadata(ctx, "JMS");

        fetchAttrs = fetchAttrsOn ? spy.subchain(
            spy.get("ID", "MSG", "JMSMessageID"), tracer.attr("messaging.message.id", "ID"),
            spy.get("TSTAMP", "MSG", "JMSTimestamp"), spy.strClock("TSTAMP", "TSTAMP"),
            tracer.attr("messaging.jms.message.timestamp", "TSTAMP"),
            spy.get("CORRELATION", "MSG", "JMSCorrelationID"),
            tracer.attr("messaging.message.conversation_id", "CORRELATION"),
            spy.get("PERSIST", "MSG", "JMSDeliveryMode"),
            tracer.attr("messaging.jms.message.delivery_mode", "PERSIST"),
            spy.get("REDELIVERY", "MSG", "JMSRedelivered"),
            tracer.attr("messaging.jms.message.redelivered", "REDELIVERY"),
            spy.get("JMSTYPE", "MSG", "JMSType"), tracer.attr("messaging.jms.message.type", "JMSTYPE"),
            spy.get("PRIORITY", "MSG", "JMSPriority"), tracer.attr("messaging.jms.message.priority", "PRIORITY"),
            spy.get("EXPIRATION", "MSG", "JMSExpiration"),
            tracer.attr("messaging.jms.message.expiration", "EXPIRATION")
        ) : null;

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
            ? tracer.copyAttrs(AttrCopy.named("propertyNames", "getObjectProperty", "MSG").prefix(propPrefix))
            : null;

        if (jms && generic) {
            instrument();
        }
    }

    private void instrument() {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        SpyProcessor injectCtx = dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, "MSG", new JmsCarrier(ctx.dyn())) : null;
        SpyProcessor dtraceResp = dtraceResp(ctx.dyn());

        // Chains as in the jms script, null slots included (the agent skips them).
        spy.add(spy.instrument("JAVAX_JMS_LISTENER")
            .onEnter(spy.fetchArg("MSG", 1),
                trace ? begin("process") : null,
                dtrace ? dtraceResp : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"), spy.markError())
            .onSubmit(submit(processMetric, "process"))
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageListener", "onMessage", "void",
                "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMS_PRODUCER1")
            .onEnter(
                traceComms ? begin("send") : null,
                spy.fetchArg("MSG", 1),
                injectCtx,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(submit(clientMetric, "send"))
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageProducer", "send", "void",
                "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMS_PRODUCER2")
            .onEnter(
                traceComms ? begin("send") : null,
                spy.fetchArg("MSG", 2),
                injectCtx,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(submit(clientMetric, "send"))
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageProducer", "send", "void",
                "javax.jms.Destination", "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMX_CONSUMER")
            .onEnter(traceComms ? begin("receive") : null)
            .onReturn(spy.fetchRetVal("MSG"),
                dtrace ? dtraceResp : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(submit(clientMetric, "receive"))
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageConsumer", "~receive.*", "javax.jms.Message")));
    }

    /** Begins the Span of a messaging operation: Trace Type, technology and operation, agent attributes. */
    private SpyProcessor begin(String op) {
        return ctx.spy().subchain(
            ctx.tracer().begin(TraceTypes.MESSAGING, traceTime),
            ctx.tracer().formatAttrs(ctx.agentAttrs(),
                "messaging.system", SYSTEM, "messaging.operation.type", op, "messaging.operation.name", op));
    }

    /** Counts the call in the metric (null when statistics are off): the constant labels go through record fields. */
    private SpyProcessor submit(CallMetric metric, String op) {
        Spy spy = ctx.spy();
        return metric == null ? null : spy.subchain(
            spy.put("MSG_SYSTEM", SYSTEM), spy.put("MSG_OP", op),
            spy.callStats(metric, "T", "MSG_SYSTEM", "MSG_OP"));
    }

    /**
     * String properties of a {@code javax.jms.Message}. A message that was already sent is read-only: its
     * {@code setStringProperty} fails, and the agent skips the carrier.
     */
    private static final class JmsCarrier implements CarrierAccess {
        private final Dyn dyn;

        JmsCarrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            JmsMessage m = dyn.as(JmsMessage.class, carrier);
            return m != null && m.propertyExists(name) ? m.getStringProperty(name) : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "setStringProperty", name, value);
        }
    }

    /** Copies the trace context headers found among the string properties of {@code MSG} into the record. */
    private static SpyProcessor dtraceResp(final Dyn dyn) {
        return rec -> {
            JmsMessage m = dyn.as(JmsMessage.class, rec.get("MSG"));
            if (m != null) {
                for (String name : Tracer.CTX_HEADERS) {
                    if (m.propertyExists(name)) {
                        rec.put(name, m.getStringProperty(name));
                    }
                }
                // TODO uber-ctx- headers missing (as in the jms script)
            }
            return rec;
        };
    }
}
