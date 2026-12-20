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

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Spring 5 (Module {@code libs/spring5}): MVC handler invocation ({@code SPRING_WEB_INVOCABLE_HANDLER}),
 * {@code RestTemplate} client requests ({@code SPRING_WEB_HTTP_CLIENT}) and RabbitMQ sends and receives
 * ({@code SPRING_AMQP_RABBIT_SEND}, {@code SPRING_AMQP_RABBIT_RECV}).
 */
public class Spring5Module extends AgentModule {

    public Spring5Module(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();

        boolean trace = cfg.bool("spring.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("spring.trace.time", tm.minTraceTime());
        boolean stats = cfg.bool("spring.stats", true);
        cfg.obsolete("spring.stats.mbean", "Spring statistics are the metrics spring.handler.duration, "
            + "http.client.request.duration and the messaging metrics");
        boolean instrumentAll = cfg.bool("spring.instrument.all", true);
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();

        if (cfg.bool("spring.instrument.invocable.handler", instrumentAll)) {
            invocableHandler(trace, traceTime, stats, dtrace);
        }

        if (cfg.bool("spring.http.client", true)) {
            httpClient(cfg.bool("spring.http.client.trace", tm.traceEnabled()),
                cfg.longValue("spring.http.client.trace.time", tm.minTraceTime()), stats, dtrace);
        }

        if (cfg.bool("spring.amqp.rabbit", true)) {
            rabbit(trace, stats, dtrace, dtraceFlags);
        }
    }

    private void invocableHandler(boolean trace, long traceTime, boolean stats, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric duration = stats ? ctx.metrics().call("spring.handler.duration", "s", "spring.handler",
            "code.function.name") : null;
        spy.add(spy.instrument("SPRING_WEB_INVOCABLE_HANDLER")
            .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("ARGS", 1),
                spy.get("BT", "THIS", "beanType"),
                spy.format("FN", "${BT.name}.${THIS.method.name}"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.SPRING, traceTime),
                    dtrace ? tracer.dtraceInput(0, Tracer.DFK_CLIENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "code.function.name", "${FN}"),
                    invokeArgs(tracer)
                ) : null)
            .onReturn(spy.fetchRetVal("RSLT"),
                trace ? spy.subchain(tracer.formatAttr("zorka.call.result", "${RSLT}")) : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"))
            .onSubmit(stats ? spy.callStats(duration, "T", "FN") : null)
            .include(spy.byMethod(0, "org.springframework.web.method.support.InvocableHandlerMethod", "doInvoke",
                null)));
    }

    /** Records the handler arguments (the {@code Object[]} in {@code ARGS}) as attributes {@code zorka.call.arg.<i>}. */
    private static SpyProcessor invokeArgs(final Tracer tracer) {
        return rec -> {
            Object args = rec.get("ARGS");
            if (args instanceof Object[]) {
                Object[] a = (Object[]) args;
                for (int i = 0; i < a.length; i++) {
                    tracer.newAttr("zorka.call.arg." + i, String.valueOf(a[i]));
                }
            }
            return rec;
        };
    }

    private void httpClient(boolean trace, long traceTime, boolean stats, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric duration = stats ? ctx.metrics().call("http.client.request.duration", "s", "http.client",
            "http.request.method", "server.address") : null;
        spy.add(spy.instrument("SPRING_WEB_HTTP_CLIENT")
            .onEnter(spy.fetchArg("REQ", 0),
                spy.get("HDR_OUT", "REQ", "headers"),
                spy.format("METHOD", "${REQ.method}"),
                requestTarget(ctx.dyn()),
                trace ? spy.subchain(
                    procHeaders(tracer, "HDR_OUT", "http.request.header."),
                    tracer.begin(TraceTypes.HTTP, traceTime),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tracer.formatAttrs(ctx.agentAttrs(), "url.full", "${REQ.URI}"),
                    tracer.attr("http.request.method", "METHOD"),
                    tracer.attr("server.address", "HOST"),
                    tracer.attr("server.port", "PORT"),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "HDR_OUT", new HttpHeadersCarrier(ctx.dyn())) : null)
                : null)
            .onReturn(spy.fetchRetVal("RESP"),
                spy.get("HDR_IN", "RESP", "headers"),
                trace ? spy.subchain(
                    tracer.formatAttr("http.response.status_code", "${RESP.rawStatusCode|RESP.statusCode.value}"),
                    procHeaders(tracer, "HDR_IN", "http.response.header."))
                : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
                tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(stats ? spy.subchain(HttpModule.methodLabel("METHOD", "METHOD_LABEL"),
                spy.callStats(duration, "T", "METHOD_LABEL", "HOST")) : null)
            .include(spy.byMethod("org.springframework.http.client.AbstractClientHttpRequest", "execute")));
    }

    /**
     * Puts {@code HOST} and {@code PORT} (null when unknown; the default port of the scheme when the URI has none)
     * from the request's {@code getURI()}; the fields are always put, as the metric label {@code HOST} needs.
     */
    private static SpyProcessor requestTarget(final Dyn dyn) {
        return rec -> {
            String host = null;
            Integer port = null;
            Object uri = dyn.get(rec.get("REQ"), "URI");
            if (uri instanceof URI) {
                URI u = (URI) uri;
                host = u.getHost();
                port = u.getPort() >= 0 ? Integer.valueOf(u.getPort()) : HttpModule.defaultPort(u.getScheme());
            }
            rec.put("HOST", host);
            rec.put("PORT", port);
            return rec;
        };
    }

    /**
     * Records the entries of the header map (Spring's {@code HttpHeaders}, a {@code Map<String, List<String>>}) in
     * {@code rec[hattr]} as attributes {@code prefix + name} (the name in lower case); a multi-value is rendered as
     * {@code ""+list}.
     */
    private static SpyProcessor procHeaders(final Tracer tracer, final String hattr, final String prefix) {
        return rec -> {
            Object hdrs = rec.get(hattr);
            if (hdrs instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) hdrs).entrySet()) {
                    Object v = e.getValue();
                    if (v != null) {
                        Object val = v;
                        if (v instanceof List) {
                            List<?> l = (List<?>) v;
                            val = l.size() == 1 ? l.get(0) : String.valueOf(l);
                        }
                        tracer.newAttr(prefix + String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), val);
                    }
                }
            }
            return rec;
        };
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
