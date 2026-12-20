package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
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
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Spring 5 (Module {@code libs/spring5}): MVC handler invocation ({@code SPRING_WEB_INVOCABLE_HANDLER}, Probe Group
 * {@code http.server}), {@code RestTemplate} client requests ({@code SPRING_WEB_HTTP_CLIENT}, an outer client begin
 * point in Probe Group {@code http.client}) and RabbitMQ sends and receives ({@code SPRING_AMQP_RABBIT_SEND},
 * {@code SPRING_AMQP_RABBIT_RECV}).
 */
public class Spring5Module extends AgentModule {

    public Spring5Module(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        ModuleConfig cfg = ctx.config();

        boolean trace = cfg.bool("spring.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("spring.trace.time", tm.minTraceTime());
        boolean stats = cfg.bool("spring.stats", true);
        cfg.obsolete("spring.stats.mbean", "Spring statistics are the metrics spring.handler.duration, "
            + "http.client.request.duration and the messaging metrics");
        cfg.obsolete("spring.instrument.all", "use http.server.instrument");
        cfg.obsolete("spring.instrument.invocable.handler", "use http.server.instrument");
        cfg.obsolete("spring.http.client", "use http.client.instrument");
        cfg.obsolete("spring.http.client.trace", "use http.trace");
        cfg.obsolete("spring.http.client.trace.time", "use http.trace.time");
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();

        invocableHandler(http, trace, traceTime, stats, dtrace);
        httpClient(http);

        if (cfg.bool("spring.amqp.rabbit", true)) {
            rabbit(trace, stats, dtrace, dtraceFlags);
        }
    }

    private void invocableHandler(HttpModule http, boolean trace, long traceTime, boolean stats, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric duration = stats ? ctx.metrics().call("spring.handler.duration", "s", "spring.handler",
            "code.function.name") : null;
        // Not a begin point: it runs inside the server Span, so it carries no guard. No arguments or result.
        http.serverGroup().add(spy.instrument("SPRING_WEB_INVOCABLE_HANDLER")
            .onEnter(spy.fetchArg("THIS", 0),
                spy.get("BT", "THIS", "beanType"),
                spy.format("FN", "${BT.name}.${THIS.method.name}"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.SPRING, traceTime),
                    dtrace ? tracer.dtraceInput(0, Tracer.DFK_CLIENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "code.function.name", "${FN}")
                ) : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"))
            .onSubmit(stats ? spy.callStats(duration, "T", "FN") : null)
            .include(spy.byMethod(0, "org.springframework.web.method.support.InvocableHandlerMethod", "doInvoke",
                null)));
    }

    /** {@code RestTemplate}'s request execution: an outer client begin point of the HTTP span model. */
    private void httpClient(HttpModule http) {
        Spy spy = ctx.spy();
        HttpHeadersCarrier headers = new HttpHeadersCarrier(ctx.dyn());
        // Null slots are skipped by the agent.
        http.clientGroup().add(spy.instrument("SPRING_WEB_HTTP_CLIENT")
            .onEnter(spy.fetchArg(HttpModule.F_REQ, 0),
                spy.get("HDR_OUT", HttpModule.F_REQ, "headers"),
                spy.format(HttpModule.F_METHOD, "${REQ.method}"),
                spy.get(HttpModule.F_URL, HttpModule.F_REQ, "URI"),
                http.clientBegin("HDR_OUT", headers))
            .onReturn(spy.fetchRetVal(HttpModule.F_RESP),
                spy.get("HDR_IN", HttpModule.F_RESP, "headers"),
                spy.format(HttpModule.F_STATUS, "${RESP.rawStatusCode|RESP.statusCode.value}"),
                http.headerAttrs("HDR_OUT", headers, true),
                http.headerAttrs("HDR_IN", headers, false))
            .onError(spy.fetchError(HttpModule.F_EX))
            .onSubmit(http.clientEnd())
            .include(spy.byMethod("org.springframework.http.client.AbstractClientHttpRequest", "execute"))
            .guard(HttpModule.CLIENT_GUARD));
    }

    /** Spring's {@code HttpHeaders}: {@code getFirst(String)} (case-insensitive), {@code add(String, String)}. */
    private static final class HttpHeadersCarrier implements CarrierAccess {
        private final Dyn dyn;

        HttpHeadersCarrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object v = dyn.call(carrier, "getFirst", name);
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "add", name, value);
        }
    }

    private void rabbit(boolean trace, boolean stats, boolean dtrace, int dtraceFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric sends = stats ? ctx.metrics().call("messaging.client.operation.duration", "s",
            "messaging.client", "messaging.system", "messaging.operation.name") : null;
        CallMetric receives = stats ? ctx.metrics().call("messaging.process.duration", "s",
            "messaging.process", "messaging.system", "messaging.operation.name") : null;

        spy.add(spy.instrument("SPRING_AMQP_RABBIT_SEND")
            .onEnter(spy.fetchArg("CHANNEL", 1),
                spy.fetchArg("EXCH", 2), spy.fetchArg("RKEY", 3), spy.fetchArg("MSG", 5),
                spy.get("CONN", "CHANNEL", "connection"),
                spy.get("PROPS", "MSG", "messageProperties"),
                spy.get("HEADERS", "PROPS", "headers"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.MESSAGING),
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "messaging.system", "rabbitmq", "messaging.operation.type", "send",
                        "messaging.operation.name", "send",
                        "messaging.destination.name", "${EXCH}",
                        "messaging.rabbitmq.destination.routing_key", "${RKEY}",
                        "messaging.rabbitmq.message.delivery_mode", "${PROPS.deliveryMode}",
                        "messaging.rabbitmq.message.content_type", "${PROPS.contentType}",
                        "messaging.rabbitmq.message.priority", "${PROPS.priority}",
                        "network.peer.port", "${CONN.port}", "network.peer.address", "${CONN.address.hostAddress}",
                        "messaging.client.id", "${CONN.id}"),
                    dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, "HEADERS", new MessageHeadersCarrier()) : null,
                    tracer.procAttr(Tracer.PA_MAP_OF_ANY, "messaging.rabbitmq.message.header.", "HEADERS"))
                : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
                tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(stats ? spy.subchain(
                spy.put("MSG_SYSTEM", "rabbitmq"), spy.put("MSG_OPERATION", "send"),
                spy.callStats(sends, "T", "MSG_SYSTEM", "MSG_OPERATION")) : null)
            .include(spy.byMethod(Spy.AC_PROTECTED,
                "org.springframework.amqp.rabbit.core.RabbitTemplate", "sendToRabbit",
                "void", "com.rabbitmq.client.Channel", "String", "String", "boolean",
                "org.springframework.amqp.core.Message")));

        spy.add(spy.instrument("SPRING_AMQP_RABBIT_RECV")
            .onEnter(spy.fetchArg("CHANNEL", 1), spy.fetchArg("MSG", 2),
                spy.get("CONN", "CHANNEL", "connection"),
                spy.get("PROPS", "MSG", "messageProperties"),
                spy.get("HEADERS", "PROPS", "headers"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.MESSAGING),
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "messaging.system", "rabbitmq", "messaging.operation.type", "process",
                        "messaging.operation.name", "process",
                        "messaging.rabbitmq.message.content_type", "${PROPS.contentType}",
                        "messaging.rabbitmq.message.priority", "${PROPS.priority}",
                        "messaging.destination.name", "${PROPS.receivedExchange}",
                        "messaging.rabbitmq.destination.routing_key", "${PROPS.receivedRoutingKey}",
                        "messaging.client.id", "${CONN.id}",
                        "network.peer.port", "${CONN.port}", "network.peer.address", "${CONN.address.hostAddress}"),
                    dtrace ? spy.subchain(
                        dtraceRecv(), tracer.dtraceInput(dtraceFlags, Tracer.DFK_CONSUMER)
                    ) : null,
                    tracer.procAttr(Tracer.PA_MAP_OF_ANY, "messaging.rabbitmq.message.header.", "HEADERS"))
                : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
                tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(stats ? spy.subchain(
                spy.put("MSG_SYSTEM", "rabbitmq"), spy.put("MSG_OPERATION", "process"),
                spy.callStats(receives, "T", "MSG_SYSTEM", "MSG_OPERATION")) : null)
            .include(spy.byMethod(Spy.AC_PROTECTED,
                "org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer", "executeListener",
                "void", "com.rabbitmq.client.Channel", "org.springframework.amqp.core.Message")));
    }

    /** Message headers of a Spring AMQP message: a JDK map (names are case-sensitive keys). */
    private static final class MessageHeadersCarrier implements CarrierAccess {
        @Override
        public String get(Object carrier, String name) {
            Object v = carrier instanceof Map ? ((Map<?, ?>) carrier).get(name) : null;
            return v != null ? v.toString() : null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void set(Object carrier, String name, String value) {
            if (carrier instanceof Map) {
                ((Map<Object, Object>) carrier).put(name, value);
            }
        }
    }

    /** Puts the trace context headers of the message headers ({@code HEADERS}) into the record. */
    private static SpyProcessor dtraceRecv() {
        return rec -> {
            Object hdrs = rec.get("HEADERS");
            if (hdrs instanceof Map) {
                copyCtx((Map<?, ?>) hdrs, rec::put);
            }
            return rec;
        };
    }

    /** Hands the trace context entries (names in {@code Tracer.CTX_HEADERS}, or {@code uberctx-*}) of a map to a sink. */
    private static void copyCtx(Map<?, ?> src, BiConsumer<String, Object> sink) {
        List<Map.Entry<?, ?>> entries = new ArrayList<Map.Entry<?, ?>>(src.entrySet());
        for (Map.Entry<?, ?> e : entries) {
            Object k = e.getKey();
            if (k instanceof String && e.getValue() != null
                && (Tracer.CTX_HEADERS.contains(k) || ((String) k).startsWith(Tracer.DH_UBER_CTX))) {
                sink.accept((String) k, e.getValue());
            }
        }
    }
}
