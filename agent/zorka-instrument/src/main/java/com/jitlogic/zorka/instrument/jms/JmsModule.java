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
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.Map;

/**
 * Generic JMS monitoring (Module {@code jms}): listeners ({@code JAVAX_JMS_LISTENER}), producers
 * ({@code JAVAX_JMS_PRODUCER1}, {@code JAVAX_JMS_PRODUCER2}) and consumers ({@code JAVAX_JMX_CONSUMER}) of
 * {@code javax.jms} messages, with message attributes, text, map and properties as options. Required by
 * {@code servers/wls} and {@code servers/glassfish}.
 */
public class JmsModule extends AgentModule {

    private static final String MBS = "java";

    private final boolean trace;
    private final long traceTime;
    private final boolean traceComms;
    private final boolean stats;
    private final String mbean;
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
        mbean = cfg.string("jms.stats.mbean", "zorka:type=ZorkaStats,name=JMS");

        boolean fetchAll = cfg.bool("jms.fetch.all", false);
        boolean fetchAttrsOn = cfg.bool("jms.fetch.attrs", jms);
        boolean fetchTextOn = cfg.bool("jms.fetch.text", fetchAll);
        boolean fetchMapOn = cfg.bool("jms.fetch.map", fetchAll);
        String mapPrefix = cfg.string("jms.fetch.map.prefix", "message.map.");
        boolean fetchPropsOn = cfg.bool("jms.fetch.props", fetchAll);
        String propPrefix = cfg.string("jms.fetch.props.prefix", "message.props.");

        trace = cfg.bool("jms.trace", tm.traceEnabled());
        traceTime = cfg.longValue("jms.trace.time", tm.minTraceTime());
        traceComms = cfg.bool("jms.trace.comms", false);

        dtrace = trace && tm.dtraceEnabled();
        dtraceInputFlags = tm.dtraceInputFlags();

        ZabbixModule.tagMetadata(ctx, "JMS");

        fetchAttrs = fetchAttrsOn ? spy.subchain(
            spy.get("ID", "MSG", "JMSMessageID"), tracer.attr("message.id", "ID"),
            spy.get("TSTAMP", "MSG", "JMSTimestamp"), spy.strClock("TSTAMP", "TSTAMP"),
            tracer.attr("message.tstamp", "TSTAMP"),
            spy.get("CORRELATION", "MSG", "JMSCorrelationID"),
            tracer.attr("message.correlation_id", "CORRELATION"),
            spy.get("PERSIST", "MSG", "JMSDeliveryMode"), tracer.attr("message.persist", "PERSIST"),
            spy.get("REDELIVERY", "MSG", "JMSRedelivered"), tracer.attr("message.redelivery", "REDELIVERY"),
            spy.get("JMSTYPE", "MSG", "JMSType"), tracer.attr("message.jms_type", "JMSTYPE"),
            spy.get("PRIORITY", "MSG", "JMSPriority"), tracer.attr("message.priority", "PRIORITY"),
            spy.get("EXPIRATION", "MSG", "JMSExpiration"), tracer.attr("message.expiration", "EXPIRATION")
        ) : null;

        fetchText = fetchTextOn ? spy.subchain(
            spy.get("TEXT", "MSG", "text"), tracer.attr("TEXT", "TEXT")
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
        SpyProcessor dtraceReq = dtraceReq(ctx.dyn());
        SpyProcessor dtraceResp = dtraceResp(ctx.dyn());

        // Chains as in the jms script, null slots included (the agent skips them).
        spy.add(spy.instrument("JAVAX_JMS_LISTENER")
            .onEnter(spy.fetchArg("MSG", 1),
                trace ? spy.subchain(
                    tracer.begin("jms", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs())
                ) : null,
                dtrace ? dtraceResp : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onError(spy.fetchError("ERR"), spy.strTime("TIME"), spy.markError())
            .onSubmit(spy.strTime("TIME"),
                stats ? spy.zorkaStats(MBS, mbean, "handled", "ALL") : null)
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageListener", "onMessage", "void",
                "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMS_PRODUCER1")
            .onEnter(
                traceComms ? spy.subchain(
                    tracer.begin("jms", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs())
                ) : null,
                spy.fetchArg("MSG", 1),
                dtrace ? tracer.dtraceOutput(0, Tracer.DFK_PRODUCER) : null,
                dtrace ? dtraceReq : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onSubmit(stats ? spy.zorkaStats(MBS, mbean, "sent", "ALL") : null)
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageProducer", "send", "void",
                "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMS_PRODUCER2")
            .onEnter(
                traceComms ? spy.subchain(
                    tracer.begin("jms", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs())
                ) : null,
                spy.fetchArg("MSG", 2),
                dtrace ? tracer.dtraceOutput(0, Tracer.DFK_PRODUCER) : null,
                dtrace ? dtraceReq : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onSubmit(stats ? spy.zorkaStats(MBS, mbean, "sent", "ALL") : null)
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageProducer", "send", "void",
                "javax.jms.Destination", "javax.jms.Message")));

        spy.add(spy.instrument("JAVAX_JMX_CONSUMER")
            .onEnter(traceComms ? spy.subchain(
                tracer.begin("jms", traceTime),
                tracer.formatAttrs(ctx.agentAttrs())
            ) : null)
            .onReturn(spy.fetchRetVal("MSG"),
                dtrace ? dtraceResp : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                fetchAttrs, fetchText, fetchMap, fetchProps)
            .onSubmit(stats ? spy.zorkaStats(MBS, mbean, "received", "ALL") : null)
            .include(spy.byInterfaceAndMethod(0, "javax.jms.MessageConsumer", "~receive.*", "javax.jms.Message")));
    }

    /** Sets the trace context headers of the record (when {@code DTRACE} is set) as string properties of {@code MSG}. */
    private static SpyProcessor dtraceReq(final Dyn dyn) {
        return rec -> {
            JmsMessage m = dyn.as(JmsMessage.class, rec.get("MSG"));
            if (rec.get("DTRACE") != null && m != null) {
                for (Map.Entry<String, Object> e : rec.entrySet()) {
                    String key = e.getKey();
                    if ((Tracer.CTX_HEADERS.contains(key) || key.startsWith(Tracer.DH_UBER_CTX))
                        && e.getValue() instanceof String) {
                        m.setStringProperty(key, (String) e.getValue());
                    }
                }
            }
            return rec;
        };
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
