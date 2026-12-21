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
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.libs.GrpcModule.args;

/**
 * RSocket interactions of rsocket-core 1.1 (Module {@code libs/rsocket}, Probe Group {@code rsocket}): every
 * request-response, request-stream and fire-and-forget request a requester makes is an {@code rpc} Async Span, every
 * one a responder handles an {@code rpc} Async Span that continues the context of the request's composite metadata;
 * both with {@code rpc.system=rsocket}, {@code rpc.method} (the route) and {@code rpc.rsocket.interaction}, counted once
 * in {@code rpc.client.duration} / {@code rpc.server.duration} at the interaction's terminal event.
 *
 * <ul>
 *   <li>{@code RSOCKET_REQUEST_METADATA} (Q1): Spring's {@code MetadataEncoder.encodeEntries}, composite encoders:
 *       begins the requester Span keyed by the encoder and adds its context as a Zipkin tracing entry, taken out of
 *       the encoder again when the encoding returns (a retried request encodes the same encoder again); an encoding
 *       that throws ends the Span as an error.</li>
 *   <li>{@code RSOCKET_REQUEST} (Q2): {@code subscribe} of the requester publishers: moves the encoder's Span to the
 *       publisher, or begins one (requests made without Spring: no context is written); a request-response or stream
 *       publisher that refuses its subscriber (a payload too big, a second subscriber after the first request
 *       ended) ends it as an error. {@code RSOCKET_REQUEST_BLOCK}: the same for a fire-and-forget sent with
 *       {@code block()}.</li>
 *   <li>{@code RSOCKET_REQUEST_CONNECT}, {@code RSOCKET_REQUEST_CONNECT_CANCEL}: {@code accept} with an error and
 *       {@code cancel} of {@code DefaultRSocketClient$FlattingInner}: a Spring request dropped while its connection
 *       is being made (no requester publisher is made) ends its encoder's Span, so that a retry gets its own.</li>
 *   <li>{@code RSOCKET_REQUEST_END}, {@code RSOCKET_REQUEST_ERROR}, {@code RSOCKET_REQUEST_SENT} (Q3): the
 *       publishers' terminal events; a cancel is not an error; a fire-and-forget whose frame was not sent is an
 *       error.</li>
 *   <li>{@code RSOCKET_REQUEST_FIRST_FRAME}, {@code RSOCKET_FRAME_SENT}: {@code sendFirstPayload} of the
 *       request-response and stream publishers, and {@code SendUtils.sendReleasingPayload}: a request whose first
 *       frame does not go out (a closed connection, a failed send) ends as an error.</li>
 *   <li>{@code RSOCKET_RESPONDER_SUBSCRIBER} (P1), {@code RSOCKET_RESPOND} (P2): the subscriber of a request-response or
 *       stream request is constructed, then {@code RSocketResponder.requestResponse/requestStream} gets the payload:
 *       begins the responder Span keyed by the subscriber. {@code RSOCKET_RESPONDER_DISPATCH} drops a subscriber the
 *       dispatch did not use.</li>
 *   <li>{@code RSOCKET_RESPONDER_FNF}: {@code handleFireAndForget}, whose subscriber is one shared instance: its Span
 *       is keyed by the dispatch and ends when the dispatch returns.</li>
 *   <li>{@code RSOCKET_RESPONDER_RESUME} (P3): the subscriber's {@code onSubscribe}: the handler's work done there gets
 *       a Call Tree.</li>
 *   <li>{@code RSOCKET_RESPONDER_END}, {@code RSOCKET_RESPONDER_ERROR} (P4): the subscribers' terminal events.</li>
 * </ul>
 *
 * <p>Needs the tracer: with {@code tracer = no} no Probe is registered and no metric declared. No data, and no metadata
 * but the route and the trace context, is read; fragmented first frames and request-channel get no Span.</p>
 */
public class RSocketModule extends AgentModule {

    /** Probe Group of the RSocket Probes. */
    public static final String GROUP = "rsocket";

    static final String[] LABELS = {"RPC_SYSTEM", "RPC_SERVICE", "RPC_METHOD"};

    private static final String CORE = "io.rsocket.core.";
    private static final String ENCODER = "org.springframework.messaging.rsocket.MetadataEncoder";
    private static final String RR_MONO = CORE + "RequestResponseRequesterMono";
    private static final String STREAM_FLUX = CORE + "RequestStreamRequesterFlux";
    private static final String FNF_MONO = CORE + "FireAndForgetRequesterMono";
    private static final String CLIENT_INNER = CORE + "DefaultRSocketClient$FlattingInner";
    private static final String RESPONDER = CORE + "RSocketResponder";
    private static final String RR_SUB = CORE + "RequestResponseResponderSubscriber";
    private static final String STREAM_SUB = CORE + "RequestStreamResponderSubscriber";
    private static final String FNF_SUB = CORE + "FireAndForgetResponderSubscriber";
    private static final String SUPPORT = CORE + "RequesterResponderSupport";
    private static final String PAYLOAD = "io.rsocket.Payload";
    private static final String SEND_UTILS = CORE + "SendUtils";
    private static final String FRAME_TYPE = "io.rsocket.frame.FrameType";
    private static final String CONNECTION = "io.rsocket.DuplexConnection";
    private static final String ALLOCATOR = "io.netty.buffer.ByteBufAllocator";
    private static final String BYTE_BUF = "io.netty.buffer.ByteBuf";
    private static final String SUBSCRIBER = "reactor.core.CoreSubscriber";
    private static final String SUBSCRIPTION = "org.reactivestreams.Subscription";
    private static final String THROWABLE = "java.lang.Throwable";
    private static final String INIT = "<init>";

    public RSocketModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("RSocket Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        boolean dtrace = tm.dtraceEnabled();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();
        Map<String, String> agentAttrs = ctx.agentAttrs();
        RSocketStash stash = new RSocketStash();
        RSocketEncoderCarrier encoderCarrier = new RSocketEncoderCarrier(dyn);
        RSocketPayloadCarrier payloadCarrier = new RSocketPayloadCarrier(dyn);

        CallMetric server = group.metrics().call("rpc.server.duration", "s", "rpc.server",
            "rpc.system", "rpc.service", "rpc.method");
        CallMetric client = group.metrics().call("rpc.client.duration", "s", "rpc.client",
            "rpc.system", "rpc.service", "rpc.method");

        group.add(
            spy.instrument("RSOCKET_REQUEST_METADATA")
                .include(spy.byMethod(0, ENCODER, "encodeEntries", null, "java.util.List"))
                .onEnter(args(spy.fetchArg("ENC", 0), spy.fetchArg("ENTRIES", 1),
                    new RSocketProcessors.EncoderStart(dyn),
                    tracer.asyncBegin(TraceTypes.RPC, "ENC"),
                    attrs(spy, tracer, "ENC", agentAttrs),
                    tracer.asyncInject("ENC", Tracer.DFK_CLIENT, dtrace ? "CARRIER" : null, encoderCarrier),
                    new RSocketProcessors.EncoderFlush(encoderCarrier, stash)))
                .onReturn(new RSocketProcessors.EncoderDone(encoderCarrier, stash, false))
                .onError(args(spy.fetchError("ERR"), new RSocketProcessors.EncoderDone(encoderCarrier, stash, true),
                    terminal(spy, tracer, "ENC", client))),

            spy.instrument("RSOCKET_REQUEST")
                .include(methods(spy, "subscribe", new String[]{SUBSCRIBER}, RR_MONO, STREAM_FLUX, FNF_MONO))
                .onEnter(args(spy.fetchArg("SUB", 1), requesterStart(spy, tracer, dyn, stash, agentAttrs)))
                .onReturn(args(new RSocketProcessors.RequesterRejected(dyn), terminal(spy, tracer, "THIS", client))),

            spy.instrument("RSOCKET_REQUEST_BLOCK")
                .include(spy.byMethod(0, FNF_MONO, "block", "java.lang.Void", Spy.SM_NOARGS))
                .onEnter(requesterStart(spy, tracer, dyn, stash, agentAttrs)),

            spy.instrument("RSOCKET_REQUEST_CONNECT")
                .include(spy.byMethod(0, CLIENT_INNER, "accept", "void", "io.rsocket.RSocket", THROWABLE))
                .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("ERR", 2),
                    new RSocketProcessors.ClientDropped(dyn, stash, false), terminal(spy, tracer, "ENC", client))),

            spy.instrument("RSOCKET_REQUEST_CONNECT_CANCEL")
                .include(spy.byMethod(0, CLIENT_INNER, "cancel", "void", Spy.SM_NOARGS))
                .onEnter(args(spy.fetchArg("THIS", 0),
                    new RSocketProcessors.ClientDropped(dyn, stash, true), terminal(spy, tracer, "ENC", client))),

            spy.instrument("RSOCKET_REQUEST_FIRST_FRAME")
                .include(spy.byMethod(0, RR_MONO, "sendFirstPayload", "void", PAYLOAD),
                    spy.byMethod(0, STREAM_FLUX, "sendFirstPayload", "void", PAYLOAD, "long"))
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("PAYLOAD", 1),
                    new RSocketProcessors.SendOpen(dyn, stash))
                .onReturn(args(new RSocketProcessors.SendClose(dyn, stash, true), terminal(spy, tracer, "THIS", client)))
                .onError(args(spy.fetchError("ERR"), new RSocketProcessors.SendClose(dyn, stash, true),
                    terminal(spy, tracer, "THIS", client))),

            spy.instrument("RSOCKET_FRAME_SENT")
                .include(spy.byMethod(0, SEND_UTILS, "sendReleasingPayload", "void",
                        "int", FRAME_TYPE, "int", PAYLOAD, CONNECTION, ALLOCATOR, "boolean"),
                    spy.byMethod(0, SEND_UTILS, "sendReleasingPayload", "void",
                        "int", FRAME_TYPE, "long", "int", PAYLOAD, CONNECTION, ALLOCATOR, "boolean"))
                .onReturn(spy.fetchArg("A3", 3), spy.fetchArg("A4", 4), new RSocketProcessors.FrameSent(stash))
                .onError(spy.fetchArg("A3", 3), spy.fetchArg("A4", 4), spy.fetchError("ERR"),
                    new RSocketProcessors.FrameSent(stash)),

            spy.instrument("RSOCKET_REQUEST_END")
                .include(spy.byMethod(0, RR_MONO, "handlePayload", "void", PAYLOAD),
                    spy.byMethod(0, RR_MONO, "handleComplete", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, RR_MONO, "cancel", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, STREAM_FLUX, "handleComplete", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, STREAM_FLUX, "cancel", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, FNF_MONO, "cancel", "void", Spy.SM_NOARGS))
                .onEnter(args(spy.fetchArg("THIS", 0), terminal(spy, tracer, "THIS", client))),

            spy.instrument("RSOCKET_REQUEST_ERROR")
                .include(matchers(methods(spy, "handleError", new String[]{THROWABLE}, RR_MONO, STREAM_FLUX),
                    methods(spy, "handlePermitError", new String[]{THROWABLE}, RR_MONO, STREAM_FLUX)))
                .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("ERR", 1),
                    terminal(spy, tracer, "THIS", client))),

            spy.instrument("RSOCKET_REQUEST_SENT")
                .include(spy.byMethod(0, FNF_MONO, "subscribe", "void", SUBSCRIBER),
                    spy.byMethod(0, FNF_MONO, "block", "java.lang.Void", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg("THIS", 0), new RSocketProcessors.SendOpen(dyn, stash))
                .onReturn(args(new RSocketProcessors.SendClose(dyn, stash, false), terminal(spy, tracer, "THIS", client)))
                .onError(args(spy.fetchError("ERR"), new RSocketProcessors.SendClose(dyn, stash, false),
                    terminal(spy, tracer, "THIS", client))),

            spy.instrument("RSOCKET_RESPONDER_SUBSCRIBER")
                .include(spy.byMethod(0, RR_SUB, INIT, "void", "int", SUPPORT),
                    spy.byMethod(0, STREAM_SUB, INIT, "void", "int", "long", SUPPORT))
                .onReturn(spy.fetchArg("THIS", 0), new RSocketProcessors.StashSubscriber(stash)),

            spy.instrument("RSOCKET_RESPONDER_DISPATCH")
                .include(spy.byMethod(0, RESPONDER, "handleRequestResponse", "void", "int", BYTE_BUF),
                    spy.byMethod(0, RESPONDER, "handleStream", "void", "int", BYTE_BUF, "long"))
                .onReturn(new RSocketProcessors.ClearSubscriber(stash))
                .onError(new RSocketProcessors.ClearSubscriber(stash)),

            spy.instrument("RSOCKET_RESPONDER_FNF")
                .include(spy.byMethod(0, RESPONDER, "handleFireAndForget", "void", "int", BYTE_BUF))
                .onEnter(new RSocketProcessors.FireAndForgetOpen(stash))
                .onReturn(args(new RSocketProcessors.FireAndForgetClose(stash), terminal(spy, tracer, "KEY", server)))
                .onError(args(spy.fetchError("ERR"), new RSocketProcessors.FireAndForgetClose(stash),
                    terminal(spy, tracer, "KEY", server))),

            spy.instrument("RSOCKET_RESPOND")
                .include(spy.byMethod(0, RESPONDER, "fireAndForget", null, PAYLOAD),
                    spy.byMethod(0, RESPONDER, "requestResponse", null, PAYLOAD),
                    spy.byMethod(0, RESPONDER, "requestStream", null, PAYLOAD))
                .onEnter(args(spy.fetchArg("PAYLOAD", 1),
                    new RSocketProcessors.ResponderStart(dyn, stash),
                    tracer.asyncBeginFrom(TraceTypes.RPC, "KEY", dtrace ? "MD" : null, payloadCarrier),
                    attrs(spy, tracer, "KEY", agentAttrs),
                    tracer.asyncAttr("KEY", "rpc.rsocket.interaction", "INTERACTION"))),

            spy.instrument("RSOCKET_RESPONDER_RESUME")
                .include(methods(spy, "onSubscribe", new String[]{SUBSCRIPTION}, RR_SUB, STREAM_SUB, FNF_SUB))
                .onEnter(spy.fetchArg("THIS", 0), new RSocketProcessors.ResponderKey(stash, false),
                    tracer.resume("KEY", TraceTypes.RPC)),

            spy.instrument("RSOCKET_RESPONDER_END")
                .include(matchers(spy.byMethod(0, RR_SUB, "onNext", "void", PAYLOAD),
                    methods(spy, "onComplete", new String[]{Spy.SM_NOARGS}, RR_SUB, STREAM_SUB),
                    methods(spy, "handleCancel", new String[]{Spy.SM_NOARGS}, RR_SUB, STREAM_SUB)))
                .onEnter(args(spy.fetchArg("THIS", 0), new RSocketProcessors.ResponderKey(stash, false),
                    terminal(spy, tracer, "KEY", server))),

            spy.instrument("RSOCKET_RESPONDER_ERROR")
                .include(methods(spy, "onError", new String[]{THROWABLE}, RR_SUB, STREAM_SUB, FNF_SUB))
                .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("ERR", 1),
                    new RSocketProcessors.ResponderKey(stash, true),
                    terminal(spy, tracer, "KEY", server))));
    }

    /** Q2 on entry: the requester publisher's Span (taken over from its encoder, or begun). */
    private static SpyDefArg[] requesterStart(Spy spy, Tracer tracer, Dyn dyn, RSocketStash stash,
                                              Map<String, String> agentAttrs) {
        return args(spy.fetchArg("THIS", 0),
            new RSocketProcessors.RequesterStart(dyn, tracer, stash),
            tracer.asyncRekey("ENC", "THIS"),
            tracer.asyncBegin(TraceTypes.RPC, "THIS"),
            attrs(spy, tracer, "THIS", agentAttrs),
            tracer.asyncAttr("THIS", "rpc.rsocket.interaction", "INTERACTION"),
            tracer.asyncInject("THIS", Tracer.DFK_CLIENT, null, null));
    }

    /** {@code method(argTypes)} of each class. */
    private static SpyMatcher[] methods(Spy spy, String method, String[] argTypes, String... classes) {
        SpyMatcher[] ret = new SpyMatcher[classes.length];
        for (int i = 0; i < classes.length; i++) {
            ret[i] = spy.byMethod(0, classes[i], method, "void", argTypes);
        }
        return ret;
    }

    /** Flattens matchers and arrays of them. */
    private static SpyMatcher[] matchers(Object... parts) {
        List<SpyMatcher> ret = new ArrayList<SpyMatcher>();
        for (Object p : parts) {
            if (p instanceof SpyMatcher[]) {
                ret.addAll(Arrays.asList((SpyMatcher[]) p));
            } else {
                ret.add((SpyMatcher) p);
            }
        }
        return ret.toArray(new SpyMatcher[0]);
    }

    /** The rpc attributes and the agent attributes ({@code agent.attrs.*}). */
    private static SpyDefArg[] attrs(Spy spy, Tracer tracer, String key, Map<String, String> agentAttrs) {
        return new SpyDefArg[]{
            tracer.asyncAttr(key, "rpc.system", "RPC_SYSTEM"),
            tracer.asyncAttr(key, "rpc.service", "RPC_SERVICE"),
            tracer.asyncAttr(key, "rpc.method", "RPC_METHOD"),
            new AgentAttrs(spy, tracer, key, agentAttrs)};
    }

    /** Error type, the labels from the Span, the end and the metric from its duration (as GRPC's terminal). */
    private static SpyDefArg[] terminal(Spy spy, Tracer tracer, String key, CallMetric metric) {
        return new SpyDefArg[]{
            new RSocketProcessors.Ending(spy, tracer, key),
            tracer.asyncAttr(key, "error.type", Spy.ERROR_TYPE),
            tracer.asyncGet(key, "rpc.system", LABELS[0]),
            tracer.asyncGet(key, "rpc.service", LABELS[1]),
            tracer.asyncGet(key, "rpc.method", LABELS[2]),
            tracer.asyncEnd(key, "ERR"),
            spy.callStats(metric, Tracer.ASYNC_DURATION, LABELS)};
    }
}
