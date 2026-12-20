package com.example.rsocketapp;

import io.netty.buffer.ByteBuf;
import io.rsocket.Payload;
import io.rsocket.core.RSocketRequester;
import io.rsocket.core.RSocketResponder;
import io.rsocket.exceptions.ApplicationErrorException;
import io.rsocket.metadata.CompositeMetadataCodec;
import io.rsocket.util.ByteBufPayload;
import org.springframework.util.MimeType;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * RSocket interactions through the fakes, as Spring's requester, rsocket-core and a Spring responder make them; the
 * tests reach them through {@code TransformingLoader.call} with JDK types only.
 */
public final class RSocketScenarios {

    static final MimeType COMPOSITE = MimeType.valueOf(CompositeMetadataCodec.COMPOSITE);
    static final MimeType ROUTING = MimeType.valueOf(CompositeMetadataCodec.ROUTING);

    static final Executor DIRECT = Runnable::run;

    /** Runs a task on a thread of its own and waits for it (the connecting thread of a requester). */
    static final Executor OTHER_THREAD = task -> {
        final Throwable[] failure = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                task.run();
            } catch (Throwable e) {
                failure[0] = e;
            }
        }, "rsocket-connect");
        t.start();
        try {
            t.join(10000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (failure[0] instanceof RuntimeException) {
            throw (RuntimeException) failure[0];
        }
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
    };

    private RSocketScenarios() {
    }

    /** Composite metadata as an application writes it: route, then entries of the given mime types. */
    public static byte[] composite(String route, Map<String, byte[]> entries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (route != null) {
            CompositeMetadataCodec.encodeAndAddMetadata(out, CompositeMetadataCodec.ROUTING,
                CompositeMetadataCodec.routing(route));
        }
        if (entries != null) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                CompositeMetadataCodec.encodeAndAddMetadata(out, e.getKey(), e.getValue());
            }
        }
        return out.toByteArray();
    }

    /**
     * A request of a requester.
     *
     * @param interaction {@code rr}, {@code stream} or {@code fnf}
     * @param entries     metadata entries the application adds (mime type to a String or a byte array), or null
     * @param mode        {@code spring} (encoded and subscribed on this thread), {@code connecting} (subscribed on
     *                    another thread), {@code async} (Spring encodes a resolved copy of the entries),
     *                    {@code plain} (rsocket-core API, route written by the application), {@code blocking} (as
     *                    {@code plain}, fire-and-forget sent with {@code block(Duration)}), {@code noncomposite}
     *                    (Spring with routing metadata only), {@code throwing} (the subscriber throws in
     *                    {@code onSubscribe})
     * @param outcome     what the responder sends back: {@code payload} (then the application cancels late),
     *                    {@code error} (then a late cancel), {@code complete} (a stream: two items, then complete),
     *                    {@code cancel} (the application cancels), {@code none}; or a failure before any
     *                    frame goes out: {@code closed} (the connection has ended), {@code rejected} (the payload
     *                    is too big), {@code sendfail} (handing the frame to the connection fails)
     */
    public static Map<String, Object> request(String interaction, String route, String data,
                                              Map<String, Object> entries, String mode, String outcome) {
        RSocketRequester core = new RSocketRequester();
        Signals<Object> s = new Signals<Object>("throwing".equals(mode));
        RuntimeException thrown = null;
        if ("closed".equals(outcome)) {
            core.terminate(new java.nio.channels.ClosedChannelException());
        } else if ("rejected".equals(outcome)) {
            core.maxFrameLength(1);
        } else if ("sendfail".equals(outcome)) {
            core.failSends();
        }
        try {
            if ("plain".equals(mode) || "blocking".equals(mode)) {
                Payload p = ByteBufPayload.create(data, composite(route, null));
                if ("blocking".equals(mode)) {
                    core.fireAndForget(p).block(java.time.Duration.ofSeconds(1));
                    s.signals.add("returned");
                } else if ("rr".equals(interaction)) {
                    core.requestResponse(p).subscribe(s);
                } else if ("stream".equals(interaction)) {
                    core.requestStream(p).subscribe(s);
                } else {
                    core.fireAndForget(p).subscribe(s);
                }
            } else {
                org.springframework.messaging.rsocket.RSocketRequester spring =
                    new org.springframework.messaging.rsocket.RSocketRequester(core,
                        "noncomposite".equals(mode) ? ROUTING : COMPOSITE);
                org.springframework.messaging.rsocket.RSocketRequester.RequestSpec spec =
                    spring.route(route).data(data);
                if (entries != null) {
                    for (Map.Entry<String, Object> e : entries.entrySet()) {
                        Object v = e.getValue();
                        spec.metadata(v instanceof String ? ((String) v).getBytes(StandardCharsets.UTF_8) : v,
                            MimeType.valueOf(e.getKey()));
                    }
                }
                if ("async".equals(mode)) {
                    spec.asyncMetadata();
                }
                Executor on = "connecting".equals(mode) ? OTHER_THREAD : DIRECT;
                if ("rr".equals(interaction)) {
                    spec.retrieveMono(s, on);
                } else if ("stream".equals(interaction)) {
                    spec.retrieveFlux(s, on);
                } else {
                    spec.send(s, on);
                }
            }
        } catch (RuntimeException e) {
            thrown = e;
        }
        if (thrown == null) {
            switch (outcome) {
                case "payload":
                    core.handlePayload(1, ByteBufPayload.create("echo " + data, null));
                    s.cancel();
                    break;
                case "error":
                    core.handleError(1, new ApplicationErrorException("boom"));
                    s.cancel();
                    break;
                case "complete":
                    core.handlePayload(1, ByteBufPayload.create("item 0", null));
                    core.handlePayload(1, ByteBufPayload.create("item 1", null));
                    core.handleComplete(1);
                    break;
                case "cancel":
                    s.cancel();
                    break;
                default:
                    break;
            }
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("frames", core.frames());
        ret.put("metadata", core.metadataSent());
        ret.put("signals", new ArrayList<String>(s.signals));
        ret.put("thrown", thrown != null ? thrown.getMessage() : null);
        ret.put("refCounts", ByteBufPayload.refCounts());
        return ret;
    }

    /**
     * One Spring request-response encoded and sent twice from the same request spec (as a retried or re-subscribed
     * {@code Mono} does): the first attempt gets an error frame, the second a payload.
     */
    public static Map<String, Object> retried(String route, String data) {
        RSocketRequester core = new RSocketRequester();
        org.springframework.messaging.rsocket.RSocketRequester.RequestSpec spec =
            new org.springframework.messaging.rsocket.RSocketRequester(core, COMPOSITE).route(route).data(data);
        Signals<Object> first = new Signals<Object>(false);
        Signals<Object> second = new Signals<Object>(false);
        spec.retrieveMono(first, DIRECT);
        core.handleError(1, new ApplicationErrorException("boom"));
        spec.retrieveMono(second, DIRECT);
        core.handlePayload(3, ByteBufPayload.create("echo " + data, null));
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("frames", core.frames());
        ret.put("metadata", core.metadataSent());
        ret.put("signals", Arrays.asList(new ArrayList<String>(first.signals), new ArrayList<String>(second.signals)));
        ret.put("refCounts", ByteBufPayload.refCounts());
        return ret;
    }

    /**
     * One Spring request-response sent through rsocket-core's client twice from the same request spec (as
     * {@code retry()} does): the first attempt ends before the connection is made, without a requester publisher;
     * the second goes out on the connection and gets a payload.
     *
     * @param first {@code refused} (the connection cannot be made) or {@code cancel} (the application cancels while
     *              connecting)
     */
    public static Map<String, Object> retriedThroughClient(String route, String data, String first) {
        RSocketRequester core = new RSocketRequester();
        io.rsocket.core.DefaultRSocketClient client = new io.rsocket.core.DefaultRSocketClient();
        org.springframework.messaging.rsocket.RSocketRequester.RequestSpec spec =
            new org.springframework.messaging.rsocket.RSocketRequester(core, COMPOSITE).route(route).data(data);
        Signals<Object> s1 = new Signals<Object>(false);
        Signals<Object> s2 = new Signals<Object>(false);
        spec.retrieveMono(s1, client);
        if ("cancel".equals(first)) {
            s1.cancel();
        } else {
            client.fail(new java.net.ConnectException("Connection refused"));
        }
        spec.retrieveMono(s2, client);
        client.connect(core);
        core.handlePayload(1, ByteBufPayload.create("echo " + data, null));
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("frames", core.frames());
        ret.put("metadata", core.metadataSent());
        ret.put("signals", Arrays.asList(new ArrayList<String>(s1.signals), new ArrayList<String>(s2.signals)));
        ret.put("refCounts", ByteBufPayload.refCounts());
        return ret;
    }

    /**
     * One rsocket-core request-response publisher subscribed twice; rsocket-core refuses the second subscriber.
     *
     * @param when {@code after} (the first request has its response) or {@code during} (the first is still waiting)
     */
    public static Map<String, Object> resubscribed(String route, String data, String when) {
        RSocketRequester core = new RSocketRequester();
        Signals<Object> s1 = new Signals<Object>(false);
        Signals<Object> s2 = new Signals<Object>(false);
        reactor.core.publisher.Mono<Payload> mono =
            core.requestResponse(ByteBufPayload.create(data, composite(route, null)));
        mono.subscribe(s1);
        if ("after".equals(when)) {
            core.handlePayload(1, ByteBufPayload.create("echo " + data, null));
            mono.subscribe(s2);
        } else {
            mono.subscribe(s2);
            core.handlePayload(1, ByteBufPayload.create("echo " + data, null));
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("signals", Arrays.asList(new ArrayList<String>(s1.signals), new ArrayList<String>(s2.signals)));
        return ret;
    }

    /** A payload whose metadata cannot be read. */
    static final class BrokenPayload extends ByteBufPayload {
        BrokenPayload(String data) {
            super(data.getBytes(StandardCharsets.UTF_8), new byte[0]);
        }

        @Override
        public ByteBuffer getMetadata() {
            throw new IllegalStateException("broken metadata");
        }
    }

    /** A payload whose metadata reads as released ({@code IllegalReferenceCountException}); its data still reads. */
    static final class ReleasedMetadataPayload extends ByteBufPayload {
        ReleasedMetadataPayload(String data, byte[] metadata) {
            super(data.getBytes(StandardCharsets.UTF_8), metadata);
        }

        @Override
        public boolean hasMetadata() {
            throw new IllegalStateException("IllegalReferenceCountException: refCnt: 0");
        }

        @Override
        public ByteBuffer getMetadata() {
            throw new IllegalStateException("IllegalReferenceCountException: refCnt: 0");
        }
    }

    /**
     * A request a responder handles.
     *
     * @param interaction {@code rr}, {@code stream} or {@code fnf}
     * @param metadata    the request's metadata, or null
     * @param data        the request's data (see {@link EchoHandler})
     * @param then        {@code cancel} (the requester cancels after the dispatch), {@code fragmented} (the first frame
     *                    has follows; the payload comes in a second frame), {@code broken} (reading the metadata
     *                    throws), {@code released} (the metadata reads as released), {@code none}
     * @param interceptor a request interceptor is configured (fire-and-forget gets a subscriber of its own)
     */
    public static Map<String, Object> respond(String interaction, byte[] metadata, String data, String then,
                                              boolean interceptor) {
        EchoHandler handler = new EchoHandler();
        RSocketResponder responder = new RSocketResponder(handler, interceptor);
        Payload p = "broken".equals(then) ? new BrokenPayload(data)
            : "released".equals(then) ? new ReleasedMetadataPayload(data, metadata)
            : ByteBufPayload.create(data, metadata);
        String type = "rr".equals(interaction) ? "REQUEST_RESPONSE"
            : "stream".equals(interaction) ? "REQUEST_STREAM" : "REQUEST_FNF";
        if ("fragmented".equals(then)) {
            responder.handleFrame(1, new ByteBuf(type, null, true), 5);
            responder.handleFrame(1, new ByteBuf("NEXT", p, false), 0);
        } else {
            responder.handleFrame(1, new ByteBuf(type, p, false), "ticks".equals(data) ? 5 : Long.MAX_VALUE);
        }
        if ("cancel".equals(then)) {
            responder.handleFrame(1, new ByteBuf("CANCEL", null, false), 0);
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("frames", responder.frames());
        ret.put("handled", new ArrayList<String>(handler.handled));
        ret.put("cancelled", new ArrayList<String>(handler.cancelled));
        ret.put("refCounts", ByteBufPayload.refCounts());
        return ret;
    }
}
