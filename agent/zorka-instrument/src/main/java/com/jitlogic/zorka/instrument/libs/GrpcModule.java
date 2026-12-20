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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * gRPC calls of grpc-java (Module {@code libs/grpc}, Probe Group {@code grpc}): every server call is an {@code rpc}
 * Async Span that continues the trace context of the request metadata, every client call an {@code rpc} Async Span
 * that writes its own context into the request metadata; both with {@code rpc.system=grpc}, {@code rpc.service},
 * {@code rpc.method} and {@code rpc.grpc.status_code}, and counted once per call in {@code rpc.server.duration} and
 * {@code rpc.client.duration} at the call's terminal event.
 *
 * <ul>
 *   <li>{@code GRPC_SERVER_CALL}: {@code ServerCallHandler.startCall} (outermost, guard {@code grpc.server}): begins the
 *       server Span keyed by the transport's {@code ServerCall}.</li>
 *   <li>{@code GRPC_SERVER_RESUME}: {@code ServerStreamListenerImpl.messagesAvailable/halfClosed/onReady}: resumes the
 *       call on the application executor, so the service method gets a Call Tree.</li>
 *   <li>{@code GRPC_SERVER_CLOSE}: {@code ServerCall.close(Status, Metadata)}: ends the Span (not for a cancelled
 *       call).</li>
 *   <li>{@code GRPC_SERVER_CLOSED}: {@code ServerStreamListenerImpl.closed(Status)}: ends a cancelled call; a client
 *       cancel after the call's deadline expired is DEADLINE_EXCEEDED.</li>
 *   <li>{@code GRPC_CLIENT_START}: {@code ClientCall.start} (outermost, guard {@code grpc.client}): begins the client Span
 *       keyed by the stub's listener and injects its context; nothing for a real call that a delayed call starts.</li>
 *   <li>{@code GRPC_CLIENT_CLOSE}: {@code ClientCall.Listener.onClose}: ends the client Span.</li>
 * </ul>
 *
 * <p>Needs the tracer: with {@code tracer = no} no Probe is registered and no metric declared. No message, metadata
 * value, status description or trailer is recorded.</p>
 */
public class GrpcModule extends AgentModule {

    /** Probe Group of the gRPC Probes. */
    public static final String GROUP = "grpc";

    /** Re-entry guards: the outermost {@code startCall} and {@code ClientCall.start} of a thread. */
    public static final String GUARD_SERVER = "grpc.server";
    public static final String GUARD_CLIENT = "grpc.client";

    static final String SYSTEM = "grpc";

    private static final String SERVER_CALL = "io.grpc.ServerCall";
    private static final String STREAM_LISTENER = "io.grpc.internal.ServerCallImpl$ServerStreamListenerImpl";
    private static final String CLIENT_CALL = "io.grpc.ClientCall";
    private static final String CLIENT_LISTENER = "io.grpc.ClientCall$Listener";
    /** Any argument type: a nested class name cannot be an argument type ({@code $} reads as a regex anchor). */
    private static final String ANY_TYPE = null;
    private static final String STATUS = "io.grpc.Status";
    private static final String METADATA = "io.grpc.Metadata";

    private static final String[] LABELS = {"RPC_SYSTEM", "RPC_SERVICE", "RPC_METHOD"};

    public GrpcModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("gRPC Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        boolean dtrace = tm.dtraceEnabled();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();
        GrpcMetadataCarrier carrier = new GrpcMetadataCarrier();
        Map<String, String> agentAttrs = ctx.agentAttrs();

        CallMetric server = group.metrics().call("rpc.server.duration", "s", "rpc.server",
            "rpc.system", "rpc.service", "rpc.method");
        CallMetric client = group.metrics().call("rpc.client.duration", "s", "rpc.client",
            "rpc.system", "rpc.service", "rpc.method");

        group.add(
            spy.instrument("GRPC_SERVER_CALL")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, "io.grpc.ServerCallHandler", "startCall", null,
                    SERVER_CALL, METADATA))
                .guard(GUARD_SERVER)
                .onEnter(args(spy.fetchArg("CALL", 1), spy.fetchArg("HEADERS", 2),
                    tracer.asyncBeginFrom(TraceTypes.RPC, "CALL", dtrace ? "HEADERS" : null, carrier),
                    spy.put("RPC_SYSTEM", SYSTEM),
                    new GrpcMethodName(dyn, "CALL", false),
                    attrs(spy, tracer, "CALL", agentAttrs)))
                .onError(args(spy.fetchError("ERR"),
                    new GrpcStatus(dyn, tracer, spy, GrpcStatus.Mode.THROWN, "CALL", null, null),
                    terminal(spy, tracer, "CALL", server))),

            spy.instrument("GRPC_SERVER_RESUME")
                .include(spy.byMethod(STREAM_LISTENER, "messagesAvailable"), spy.byMethod(STREAM_LISTENER, "halfClosed"),
                    spy.byMethod(STREAM_LISTENER, "onReady"))
                .onEnter(spy.fetchArg("THIS", 0), spy.get("CALL", "THIS", "call"),
                    tracer.resume("CALL", TraceTypes.RPC)),

            spy.instrument("GRPC_SERVER_CLOSE")
                .include(spy.bySuperclassAndMethod(Spy.AC_PUBLIC, SERVER_CALL, "close", "void", STATUS, METADATA))
                .onEnter(args(spy.fetchArg("CALL", 0), spy.fetchArg("STATUS", 1),
                    new GrpcStatus(dyn, tracer, spy, GrpcStatus.Mode.SERVER_CLOSE, "CALL", "STATUS", null),
                    terminal(spy, tracer, "CALL", server))),

            spy.instrument("GRPC_SERVER_CLOSED")
                .include(spy.byMethod(0, STREAM_LISTENER, "closed", "void", STATUS))
                .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("STATUS", 1), spy.get("CALL", "THIS", "call"),
                    new GrpcStatus(dyn, tracer, spy, GrpcStatus.Mode.SERVER_CLOSED, "CALL", "STATUS", "THIS"),
                    terminal(spy, tracer, "CALL", server))),

            spy.instrument("GRPC_CLIENT_START")
                .include(spy.bySuperclassAndMethod(Spy.AC_PUBLIC, CLIENT_CALL, "start", "void", ANY_TYPE, METADATA))
                .guard(GUARD_CLIENT)
                .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("LISTENER", 1), spy.fetchArg("HEADERS", 2),
                    new GrpcDelayedStart(dyn, tracer, "LISTENER"),
                    tracer.asyncBegin(TraceTypes.RPC, "LISTENER"),
                    spy.put("RPC_SYSTEM", SYSTEM),
                    new GrpcMethodName(dyn, "THIS", true),
                    attrs(spy, tracer, "LISTENER", agentAttrs),
                    tracer.asyncInject("LISTENER", Tracer.DFK_CLIENT, dtrace ? "HEADERS" : null, carrier)))
                .onError(args(spy.fetchError("ERR"),
                    new GrpcStatus(dyn, tracer, spy, GrpcStatus.Mode.THROWN, "LISTENER", null, null),
                    terminal(spy, tracer, "LISTENER", client))),

            spy.instrument("GRPC_CLIENT_CLOSE")
                .include(spy.bySuperclassAndMethod(Spy.AC_PUBLIC, CLIENT_LISTENER, "onClose", "void", STATUS,
                    METADATA))
                .onEnter(args(spy.fetchArg("LISTENER", 0), spy.fetchArg("STATUS", 1),
                    new GrpcStatus(dyn, tracer, spy, GrpcStatus.Mode.CLIENT_CLOSE, "LISTENER", "STATUS", null),
                    terminal(spy, tracer, "LISTENER", client))));
    }

    /** The rpc attributes and, as on every Module's Spans, the agent attributes ({@code agent.attrs.*}). */
    private static SpyDefArg[] attrs(Spy spy, Tracer tracer, String key, Map<String, String> agentAttrs) {
        return new SpyDefArg[]{
            tracer.asyncAttr(key, "rpc.system", "RPC_SYSTEM"),
            tracer.asyncAttr(key, "rpc.service", "RPC_SERVICE"),
            tracer.asyncAttr(key, "rpc.method", "RPC_METHOD"),
            new AgentAttrs(spy, tracer, key, agentAttrs)};
    }

    /**
     * Puts each agent attribute on the Async Span of {@code key}. One processor, so that the Module's shape does not
     * depend on the host's name or the process id.
     */
    static final class AgentAttrs implements SpyProcessor {

        private final List<SpyProcessor> chain = new ArrayList<SpyProcessor>();

        AgentAttrs(Spy spy, Tracer tracer, String key, Map<String, String> attrs) {
            for (Map.Entry<String, String> e : new TreeMap<String, String>(attrs).entrySet()) {
                if (e.getValue() != null) {
                    String field = "AGENT." + e.getKey();
                    chain.add(spy.put(field, e.getValue()));
                    chain.add(tracer.asyncAttr(key, e.getKey(), field));
                }
            }
        }

        @Override
        public Map<String, Object> process(Map<String, Object> record) {
            Map<String, Object> r = record;
            for (SpyProcessor p : chain) {
                r = p.process(r);
                if (r == null) {
                    return null;
                }
            }
            return r;
        }
    }

    /**
     * After {@link GrpcStatus}: status attribute and error type on the Span, the labels from the Span, the end (which
     * sets {@link Tracer#ASYNC_DURATION} only for the call that ended it) and the metric from that duration.
     */
    private static SpyDefArg[] terminal(Spy spy, Tracer tracer, String key, CallMetric metric) {
        return new SpyDefArg[]{
            tracer.asyncAttr(key, "rpc.grpc.status_code", "CODE"),
            tracer.asyncAttr(key, "error.type", Spy.ERROR_TYPE),
            tracer.asyncGet(key, "rpc.system", LABELS[0]),
            tracer.asyncGet(key, "rpc.service", LABELS[1]),
            tracer.asyncGet(key, "rpc.method", LABELS[2]),
            tracer.asyncEnd(key, "ERR"),
            spy.callStats(metric, Tracer.ASYNC_DURATION, LABELS)};
    }

    /** Flattens probes, processors and arrays of them into the arguments of one stage. */
    private static SpyDefArg[] args(Object... parts) {
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        for (Object p : parts) {
            if (p instanceof SpyDefArg[]) {
                ret.addAll(Arrays.asList((SpyDefArg[]) p));
            } else {
                ret.add((SpyDefArg) p);
            }
        }
        return ret.toArray(new SpyDefArg[0]);
    }
}
