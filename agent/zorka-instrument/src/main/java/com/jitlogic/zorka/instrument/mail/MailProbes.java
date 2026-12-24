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
package com.jitlogic.zorka.instrument.mail;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProbe;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Map;
import java.util.Properties;

/**
 * The Probes of group {@code mail}: {@code MAIL_SPRING_SEND}, {@code MAIL_TRANSPORT_SEND} and
 * {@code MAIL_TRANSPORT_SEND_MESSAGE}. All have the re-entry guard {@code mail.send}, so the outermost send on a
 * thread makes the one Span and the one metric record. Of the application's objects they read the sender's or
 * transport's configuration, the length of the argument array and {@code Message.getSession()}; never recipients,
 * sender address, subject, headers or content, and they write nothing into the message.
 *
 * <p>Record fields: {@code SENDER}, {@code TRANSPORT}, {@code MSG}, {@code COUNT} (messages), {@code ADDRESS} and
 * {@code PORT} (server), {@code ERR}.</p>
 */
final class MailProbes {

    private static final String GUARD = "mail.send";
    private static final String SPRING_SENDER = "org.springframework.mail.MailSender";
    private static final String[] TRANSPORTS = {"jakarta.mail.Transport", "javax.mail.Transport"};

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final TracerModule tracing;
    private final CallMetric metric;

    MailProbes(ModuleContext ctx, ProbeGroup group, TracerModule tracing) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = group;
        this.tracing = tracing;
        this.metric = group.metrics().call("mail.client.operation.duration", "s", "mail.client", "server.address");
    }

    void register() {
        group.add(
            send("MAIL_SPRING_SEND", springSend(), spy.fetchArg("SENDER", 0), spy.fetchArg("MSG", 1))
                .include(spy.byAnyInterfaceAndMethod(SPRING_SENDER, "send")),
            send("MAIL_TRANSPORT_SEND", transportSend(), spy.fetchArg("MSG", 0))
                .include(spy.byMethod(TRANSPORTS[0], "send"), spy.byMethod(TRANSPORTS[1], "send")),
            send("MAIL_TRANSPORT_SEND_MESSAGE", sendMessage(), spy.fetchArg("TRANSPORT", 0))
                .include(spy.bySuperclassAndMethod(TRANSPORTS[0], "sendMessage"),
                    spy.bySuperclassAndMethod(TRANSPORTS[1], "sendMessage")));
    }

    /**
     * @param server  stores the server and the message count of the call
     * @param fetched what {@code server} reads
     */
    private SpyDefinition send(String name, SpyProcessor server, SpyProbe... fetched) {
        SpyDefArg[] enter = new SpyDefArg[fetched.length + 2];
        System.arraycopy(fetched, 0, enter, 0, fetched.length);
        enter[fetched.length] = server;
        enter[fetched.length + 1] = begin();
        return spy.instrument(name).guard(GUARD)
            .onEnter(enter)
            .onError(spy.fetchError("ERR"), error())
            .onSubmit(spy.callStats(metric, "T", "ADDRESS"));
    }

    /** With tracing, the {@code mail} Span of the call, a trace of its own when none is active. */
    private SpyProcessor begin() {
        return tracing.traceEnabled() ? spy.subchain(
            tracer.begin(TraceTypes.MAIL, tracing.minTraceTime()),
            tracing.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
            tracer.formatAttrs(ctx.agentAttrs(), "mail.operation", "send"),
            tracer.attr("mail.message.count", "COUNT"),
            tracer.attr("server.address", "ADDRESS"),
            tracer.attr("server.port", "PORT")) : null;
    }

    private SpyProcessor error() {
        final boolean trace = tracing.traceEnabled();
        return rec -> {
            Object err = rec.get("ERR");
            String type = err != null ? err.getClass().getName() : null;
            if (type != null) {
                rec.put(Spy.ERROR_TYPE, type);
            }
            if (trace) {
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
                if (type != null) {
                    tracer.newAttr("error.type", type);
                }
            }
            return rec;
        };
    }

    /**
     * {@code MailSender.send}: the server of a sender with the getters of {@code JavaMailSenderImpl}, with the
     * properties of its session when it has one already, else its {@code javaMailProperties}. {@code getSession()}
     * is never called: it creates the Session. A sender without a protocol of its own (the default) sends with
     * {@code mail.transport.protocol} of those properties.
     */
    private SpyProcessor springSend() {
        return rec -> {
            Object messages = rec.get("MSG");
            rec.put("COUNT", messages instanceof Object[] ? ((Object[]) messages).length : 1);
            Object sender = rec.get("SENDER");
            server(rec, () -> {
                Object port = dyn.get(sender, "getPort()");
                if (!(port instanceof Integer)) {
                    return null;
                }
                Object session = dyn.get(sender, ".session");
                Object props = session != null ? dyn.get(session, "getProperties()")
                    : dyn.get(sender, "getJavaMailProperties()");
                Properties mail = properties(props);
                String protocol = text(dyn.get(sender, "getProtocol()"));
                if (protocol == null && mail != null) {
                    protocol = mail.getProperty("mail.transport.protocol");
                }
                return MailServer.resolve(text(dyn.get(sender, "getHost()")), (Integer) port, protocol, mail);
            });
            return rec;
        };
    }

    /** Static {@code Transport.send}: the server of the message's session, else of the system properties. */
    private SpyProcessor transportSend() {
        return rec -> {
            rec.put("COUNT", 1);
            Object message = rec.get("MSG");
            server(rec, () -> {
                Object session = dyn.get(message, "getSession()");
                Properties props = session != null ? properties(dyn.get(session, "getProperties()"))
                    : System.getProperties();
                String protocol = props != null ? props.getProperty("mail.transport.protocol.rfc822") : null;
                return MailServer.resolve(null, -1, protocol, props);
            });
            return rec;
        };
    }

    /** {@code Transport.sendMessage}: the server of the transport's {@code URLName} and session. */
    private SpyProcessor sendMessage() {
        return rec -> {
            rec.put("COUNT", 1);
            Object transport = rec.get("TRANSPORT");
            server(rec, () -> {
                Object url = dyn.get(transport, "getURLName()");
                Object port = dyn.get(url, "getPort()");
                Object session = dyn.get(transport, ".session");
                return MailServer.resolve(text(dyn.get(url, "getHost()")),
                    port instanceof Integer ? (Integer) port : -1, text(dyn.get(url, "getProtocol()")),
                    properties(dyn.get(session, "getProperties()")));
            });
            return rec;
        };
    }

    /** Computes the server of a call; a null one is unknown. */
    private interface Lookup {
        MailServer server();
    }

    /**
     * Stores {@code ADDRESS} and {@code PORT}. {@code ADDRESS} is always stored, null when unknown: a record without
     * the label field is not counted.
     */
    private static void server(Map<String, Object> rec, Lookup lookup) {
        MailServer server = null;
        try {
            server = lookup.server();
        } catch (RuntimeException e) {
            // the application's own Properties threw: no server
        }
        rec.put("ADDRESS", server != null ? server.address() : null);
        rec.put("PORT", server != null ? server.port() : null);
    }

    private static String text(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static Properties properties(Object o) {
        return o instanceof Properties ? (Properties) o : null;
    }
}
