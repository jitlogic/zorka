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

package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Body codec data on the {@code http} Spans (Module {@code http/spring-codec}, Probe Group {@code http.codec}): the
 * time, size and media type of request and response bodies read or written by Spring MVC's message converters and
 * by WebFlux/WebClient codecs, and the codec duration metrics.
 *
 * <ul>
 *   <li>{@code CODEC_MVC_READ}, {@code CODEC_MVC_WRITE}: Spring MVC's two converter call sites,
 *       {@code readWithMessageConverters(HttpInputMessage, MethodParameter, Type)} and
 *       {@code writeWithMessageConverters(T, MethodParameter, ServletServerHttpRequest, ServletServerHttpResponse)};
 *       only on a thread bound to an open server request (the thread forms of {@link HttpModule}).</li>
 *   <li>{@code CODEC_WRITE}: exit of the generic {@code EncoderHttpMessageWriter.write}: its hints map leads to its
 *       message (the response of an open server request, or a client request), unless the {@code Content-Type} is a
 *       streaming one.</li>
 *   <li>{@code CODEC_READ}, {@code CODEC_DECODE_RELAY}: a {@code Decoder}'s publisher form entered inside the generic
 *       {@code DecoderHttpMessageReader.read}/{@code readMono}: its hints map leads to the reader's server request
 *       (client responses are never recorded).</li>
 *   <li>{@code CODEC_HINTS}: a map {@code Hints.merge} makes leads where its argument leads (the Jackson codecs copy
 *       the hints under a non-empty Reactor context).</li>
 *   <li>{@code CODEC_DECODE_VALUE}, {@code CODEC_ENCODE_VALUE}, {@code CODEC_ENCODE_VALUE_J3}: the synchronous
 *       per-value calls (any {@code Decoder}'s {@code decode(DataBuffer, ...)}; {@code encodeValue} and
 *       {@code encodeStreamingValue} of the Jackson 2 and the Jackson 3 encoder): the message of their hints map, then
 *       its native request or response, names the open server or WebClient request; sums per message go to its Span,
 *       each call is one metric observation. Nothing without such a request.</li>
 * </ul>
 *
 * <p>Attributes follow the request's tracing; the metrics follow {@code http.stats}. Application objects, publishers,
 * buffers and values are never wrapped or replaced, and body contents are never read. Every processor catches
 * {@code RuntimeException}.</p>
 */
public class SpringCodecModule extends AgentModule {

    static final String MVC = "org.springframework.web.servlet.mvc.method.annotation.";
    static final String ARG_RESOLVER = MVC + "AbstractMessageConverterMethodArgumentResolver";
    static final String RET_PROCESSOR = MVC + "AbstractMessageConverterMethodProcessor";

    static final String CODEC = "org.springframework.http.codec.";
    static final String CORE_CODEC = "org.springframework.core.codec.";
    static final String WRITER = CODEC + "EncoderHttpMessageWriter";
    static final String READER = CODEC + "DecoderHttpMessageReader";
    static final String DECODER = CORE_CODEC + "Decoder";
    static final String HINTS = CORE_CODEC + "Hints";
    static final String PUBLISHER = "org.reactivestreams.Publisher";
    static final String RESOLVABLE = "org.springframework.core.ResolvableType";
    static final String MAP = "java.util.Map";
    static final String MIME = "org.springframework.util.MimeType";
    static final String BUFFER = "org.springframework.core.io.buffer.DataBuffer";
    static final String JACKSON2_ENCODER = CODEC + "json.AbstractJackson2Encoder";
    static final String JACKSON3_ENCODER = CODEC + "AbstractJacksonEncoder";

    /** Media types of streaming responses (STREAMING's): no relay entry. */
    static final Set<String> STREAMING = new HashSet<String>(Arrays.asList("text/event-stream",
        "application/x-ndjson", "application/stream+json"));
    /** Messages Spring makes of one part of a multipart request ({@code @RequestPart}): not the request's body. */
    static final Set<String> PARTS = new HashSet<String>(Arrays.asList(
        "org.springframework.web.multipart.support.RequestPartServletServerHttpRequest",
        "org.springframework.web.reactive.result.method.annotation.RequestPartMethodArgumentResolver"
            + "$PartServerHttpRequest"));
    /** Most decorators unwrapped on the way to a message's native request or response. */
    static final int MAX_UNWRAP = 8;

    static final String REQ_MEDIA = "http.request.body.media_type";
    static final String RESP_MEDIA = "http.response.body.media_type";
    static final String REQ_SIZE = "http.request.body.size";
    static final String RESP_SIZE = "http.response.body.size";
    static final String REQ_DURATION = "http.request.body.codec_duration";
    static final String RESP_DURATION = "http.response.body.codec_duration";

    private static final String MSG = "MSG";
    private static final String ERR = "ERR";
    private static final String HINTS_F = "HINTS";
    private static final String PREV = "PREV";
    private static final String A = "A";
    private static final String B = "B";
    private static final String RET = "RET";
    private static final String SIZE = "SIZE";
    private static final String OUTER = "OUTER";
    /** {@code PREV} value of a thread that had no current read message. */
    private static final Object NONE = new Object();

    private final HttpModule http;
    private final Dyn dyn;
    private final ProbeGroup group;
    /** Codec metrics by side; null without {@code http.stats}. */
    private final CallMetric serverRequest;
    private final CallMetric serverResponse;
    private final CallMetric clientRequest;
    /** Hints maps and messages to their message's entry. */
    private final RequestRegistry<CodecMessage> relay;
    /** The message the generic reader of the calling thread is reading (an open server request's), or none. */
    private final ThreadLocal<Object> readMessage = new ThreadLocal<Object>();
    /** Set while the thread is in a per-value {@code decode}: its bridge or super call is not one more. */
    private final ThreadLocal<Boolean> decoding = new ThreadLocal<Boolean>();

    public SpringCodecModule(ModuleContext ctx) {
        super(ctx);
        http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        group = ctx.group("http.codec");
        boolean stats = http.stats();
        serverRequest = stats ? group.metrics().call("http.server.request.body.codec.duration", "s",
            "http.server.request.body.codec") : null;
        serverResponse = stats ? group.metrics().call("http.server.response.body.codec.duration", "s",
            "http.server.response.body.codec") : null;
        clientRequest = stats ? group.metrics().call("http.client.request.body.codec.duration", "s",
            "http.client.request.body.codec") : null;
        ModuleConfig cfg = ctx.config();
        relay = new RequestRegistry<CodecMessage>(cfg.intValue("tracer.async.max", 10000),
            cfg.longValue("tracer.async.timeout", 300000L) * 1000000L, System::nanoTime, m -> { });
        group.metrics().onCollect(relay::sweep);
        mvc();
        relays();
        values();
    }

    /** @return the relay table (for tests) */
    RequestRegistry<CodecMessage> relay() {
        return relay;
    }

    /** WebFlux and WebClient: hints maps of the generic writer and reader, and their copies, lead to the message. */
    private void relays() {
        Spy spy = ctx.spy();
        group.add(
            spy.instrument("CODEC_WRITE")
                .onReturn(spy.fetchArg(MSG, 4), spy.fetchArg(HINTS_F, 5), writeRelay())
                .include(spy.byMethod(Spy.AC_PUBLIC, WRITER, "write", null, PUBLISHER, RESOLVABLE,
                    "org.springframework.http.MediaType", "org.springframework.http.ReactiveHttpOutputMessage", MAP)),
            spy.instrument("CODEC_READ")
                .onEnter(spy.fetchArg(MSG, 2), readEnter())
                .onSubmit(readExit())
                .include(spy.byMethod(Spy.AC_PUBLIC, READER, "~^read(Mono)?$", null, RESOLVABLE,
                    "org.springframework.http.ReactiveHttpInputMessage", MAP)),
            spy.instrument("CODEC_DECODE_RELAY")
                .onEnter(spy.fetchArg(HINTS_F, 4), decodeRelay())
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, DECODER, "~^decode(ToMono)?$", null, PUBLISHER,
                    RESOLVABLE, MIME, MAP)),
            spy.instrument("CODEC_HINTS")
                .onReturn(spy.fetchArg(A, 0), spy.fetchArg(B, 1), spy.fetchRetVal(RET), mergeRelay())
                .include(spy.byMethod(Spy.AC_PUBLIC, HINTS, "merge", null)));
    }

    /**
     * The generic writer returned: its hints lead to its message, unless the response is a streaming one or a server
     * response whose request is not open (it never will be). A WebClient message is linked before its request is known.
     */
    private SpyProcessor writeRelay() {
        return rec -> {
            try {
                Object msg = rec.get(MSG);
                Object hints = rec.get(HINTS_F);
                if (usable(hints) && msg != null && !closedResponse(msg)
                    && !STREAMING.contains(mediaType(dyn.call(msg, "getHeaders")))) {
                    relayTo(msg, hints);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** @return true for a server response whose request is not open (not monitored, or ended) */
    private boolean closedResponse(Object message) {
        Object nat = dyn.get(undecorated(message), "nativeResponse");
        return nat != null && !http.serverOpen(nat);
    }

    /** The generic reader begins: its message is the thread's current read message if an open server request's. */
    private SpyProcessor readEnter() {
        return rec -> {
            try {
                Object prev = readMessage.get();
                rec.put(PREV, prev != null ? prev : NONE);
                Object msg = rec.get(MSG);
                Object nat = msg != null && !part(msg) ? nativeOf(msg) : null;
                if (nat != null && http.serverOpen(nat)) {
                    readMessage.set(msg);
                } else {
                    readMessage.remove();
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** The generic reader returned or failed: the thread's earlier read message, if any, is back. */
    private SpyProcessor readExit() {
        return rec -> {
            Object prev = rec.get(PREV);
            if (prev == null) {
                return rec;
            }
            if (prev == NONE) {
                readMessage.remove();
            } else {
                readMessage.set(prev);
            }
            return rec;
        };
    }

    /** A decoder's publisher form entered inside the generic reader: its hints lead to the reader's message. */
    private SpyProcessor decodeRelay() {
        return rec -> {
            try {
                Object msg = readMessage.get();
                Object hints = rec.get(HINTS_F);
                if (msg != null && usable(hints)) {
                    relayTo(msg, hints);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code Hints.merge} returned a new non-empty map: it leads where one of its map arguments leads. */
    private SpyProcessor mergeRelay() {
        return rec -> {
            try {
                Object ret = rec.get(RET);
                Object a = rec.get(A);
                Object b = rec.get(B);
                if (relay.size() == 0 || !usable(ret) || ret == a || ret == b) {
                    return rec;
                }
                CodecMessage m = usable(a) ? relay.get(a) : null;
                if (m == null && usable(b)) {
                    m = relay.get(b);
                }
                if (m != null) {
                    link(ret, m);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** WebFlux and WebClient: the synchronous per-value codec calls. */
    private void values() {
        Spy spy = ctx.spy();
        group.add(
            spy.instrument("CODEC_DECODE_VALUE")
                .onEnter(spy.fetchArg(B, 1), spy.fetchArg(HINTS_F, 4), decodeEnter())
                .onError(spy.fetchError(ERR))
                .onSubmit(decodeExit())
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, DECODER, "decode", null, BUFFER, RESOLVABLE, MIME,
                    MAP)),
            encodeProbe(spy, "CODEC_ENCODE_VALUE", JACKSON2_ENCODER),
            encodeProbe(spy, "CODEC_ENCODE_VALUE_J3", JACKSON3_ENCODER));
    }

    /**
     * {@code encodeValue(value, factory, type, mime, hints)} and the private {@code encodeStreamingValue(value,
     * factory, hints, writer, builder, prefix, suffix)} of a Jackson encoder: the hints are argument 5 or 3, told by
     * their type (the other method's argument there is no {@code Map}).
     */
    private SpyDefinition encodeProbe(Spy spy, String name, String encoder) {
        return spy.instrument(name)
            .onEnter(spy.fetchArg(A, 3), spy.fetchArg(B, 5))
            .onReturn(spy.fetchRetVal(RET))
            .onError(spy.fetchError(ERR))
            .onSubmit(encodeExit())
            .include(spy.byMethod(Spy.AC_PUBLIC, encoder, "encodeValue", null),
                spy.byMethod(0, encoder, "encodeStreamingValue", null));
    }

    /** A per-value decode begins: the buffer's readable bytes, before the decoder reads them. */
    private SpyProcessor decodeEnter() {
        return rec -> {
            if (decoding.get() != null) {
                return rec;
            }
            decoding.set(Boolean.TRUE);
            rec.put(OUTER, Boolean.TRUE);
            try {
                Object hints = rec.get(HINTS_F);
                if (relay.size() > 0 && usable(hints) && relay.get(hints) != null) {
                    Object size = dyn.call(rec.get(B), "readableByteCount");
                    if (size != null) {
                        rec.put(SIZE, size);
                    }
                }
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    private SpyProcessor decodeExit() {
        return rec -> {
            if (rec.get(OUTER) == null) {
                return rec;
            }
            decoding.remove();
            try {
                body(rec, rec.get(HINTS_F), rec.get(SIZE), true);
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    private SpyProcessor encodeExit() {
        return rec -> {
            try {
                Object a = rec.get(A);
                Object hints = a instanceof Map ? a : rec.get(B);
                if (relay.size() > 0 && usable(hints) && relay.get(hints) != null) {
                    Object buffer = rec.get(RET);
                    body(rec, hints, buffer != null ? dyn.call(buffer, "readableByteCount") : null, false);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * A finished per-value call with {@code hints} that read or wrote {@code size} bytes (null: unknown): the running
     * totals of its message on the open server request, or, for an encoded body, on the open WebClient request, of the
     * message's native request or response, and one metric observation; nothing without either.
     */
    private void body(Map<String, Object> rec, Object hints, Object size, boolean decoded) {
        CodecMessage m = usable(hints) ? relay.get(hints) : null;
        Object msg = m != null ? m.message() : null;
        Object nat = msg != null ? nativeOf(msg) : null;
        if (nat == null) {
            return;
        }
        boolean server = http.serverOpen(nat);
        if (!server && decoded) {
            return;
        }
        Object t = rec.get("T");
        long nanos = t instanceof Long ? (Long) t : 0L;
        boolean request = decoded || !server;
        if (!set(server, nat, request ? REQ_DURATION : RESP_DURATION, m.addNanos(nanos) / 1e9)) {
            return;
        }
        m.seenOpen();
        if (size instanceof Integer) {
            set(server, nat, request ? REQ_SIZE : RESP_SIZE, m.addBytes((Integer) size));
        }
        set(server, nat, request ? REQ_MEDIA : RESP_MEDIA, mediaType(dyn.call(msg, "getHeaders")));
        record(decoded ? serverRequest : server ? serverResponse : clientRequest, nanos, rec.get(ERR));
    }

    /** Sets an attribute of the server or client request of {@code nat}; @return false when no request is open */
    private boolean set(boolean server, Object nat, String name, Object value) {
        if (!server) {
            return http.setClientAttr(nat, name, value);
        }
        if (value != null) {
            http.setServerAttr(nat, name, value);
        }
        return true;
    }

    /** @return true for the message of one part of a multipart request */
    private static boolean part(Object message) {
        return message != null && PARTS.contains(message.getClass().getName());
    }

    /** @return true while the server request or the WebClient request of a native request or response is open */
    private boolean requestOpen(Object nat) {
        return http.serverOpen(nat) || http.clientOwner(nat) != null;
    }

    /**
     * Registers {@code hints} under the entry of {@code message} (made now if needed); nothing for a message without
     * a native request or response, whose request cannot be found.
     */
    private void relayTo(Object message, Object hints) {
        CodecMessage m = relay.get(message);
        if (m == null) {
            Object nat = nativeOf(message);
            if (nat == null) {
                return;
            }
            CodecMessage n = new CodecMessage(message, nat, this::requestOpen);
            if (relay.put(message, n)) {
                m = n;
            } else {
                m = relay.get(message);
                if (m == null) {
                    TracerModule.countAsyncOverflow();
                    return;
                }
            }
        }
        link(hints, m);
    }

    /** Registers {@code key} under {@code m}; a key held already stays, a full table counts an overflow. */
    private void link(Object key, CodecMessage m) {
        if (relay.get(key) == null && !relay.put(key, m) && relay.get(key) == null) {
            TracerModule.countAsyncOverflow();
        }
    }

    /** @return true for a non-empty {@code Map} (an empty one is never a key: Spring shares it) */
    private static boolean usable(Object hints) {
        return hints instanceof Map && !((Map<?, ?>) hints).isEmpty();
    }

    /**
     * @return the native request or response under a message ({@code getDelegate()} unwrapped, at most
     *         {@link #MAX_UNWRAP} times, then {@code getNativeRequest()} or {@code getNativeResponse()}), or null
     */
    Object nativeOf(Object message) {
        Object m = undecorated(message);
        Object n = dyn.get(m, "nativeRequest");
        return n != null ? n : dyn.get(m, "nativeResponse");
    }

    /** @return the message under its decorators */
    private Object undecorated(Object message) {
        Object m = message;
        for (int i = 0; i < MAX_UNWRAP; i++) {
            Object d = dyn.get(m, "delegate");
            if (d == null || d == m) {
                break;
            }
            m = d;
        }
        return m;
    }

    /** Spring MVC: the two converter call sites. */
    private void mvc() {
        Spy spy = ctx.spy();
        group.add(
            spy.instrument("CODEC_MVC_READ")
                .onEnter(spy.fetchArg(MSG, 1))
                .onError(spy.fetchError(ERR))
                .onSubmit(mvcBody(true))
                .include(spy.byMethod(Spy.AC_PROTECTED, ARG_RESOLVER, "readWithMessageConverters", null,
                    "org.springframework.http.HttpInputMessage", "org.springframework.core.MethodParameter",
                    "java.lang.reflect.Type")),
            spy.instrument("CODEC_MVC_WRITE")
                .onEnter(spy.fetchArg(MSG, 4))
                .onError(spy.fetchError(ERR))
                .onSubmit(mvcBody(false))
                .include(spy.byMethod(Spy.AC_PROTECTED, RET_PROCESSOR, "writeWithMessageConverters", null,
                    "java.lang.Object", "org.springframework.core.MethodParameter",
                    "org.springframework.http.server.ServletServerHttpRequest",
                    "org.springframework.http.server.ServletServerHttpResponse")));
    }

    /**
     * A finished converter call on a thread bound to an open server request: media type and {@code Content-Length}
     * (when known) of the message in {@code MSG}, the duration, and one metric observation.
     */
    private SpyProcessor mvcBody(final boolean request) {
        return rec -> {
            try {
                Object msg = rec.get(MSG);
                if (!http.serverActive() || part(msg)) {
                    return rec;
                }
                Object t = rec.get("T");
                long nanos = t instanceof Long ? (Long) t : 0L;
                Object headers = dyn.call(msg, "getHeaders");
                String media = mediaType(headers);
                if (media != null) {
                    http.setServerAttr(request ? REQ_MEDIA : RESP_MEDIA, media);
                }
                Object len = headers != null ? dyn.call(headers, "getContentLength") : null;
                if (len instanceof Long && (Long) len >= 0) {
                    http.setServerAttr(request ? REQ_SIZE : RESP_SIZE, len);
                }
                http.setServerAttr(request ? REQ_DURATION : RESP_DURATION, nanos / 1e9);
                record(request ? serverRequest : serverResponse, nanos, rec.get(ERR));
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /** @return {@code type/subtype} of the {@code Content-Type} of Spring's {@code HttpHeaders}, lower-cased; or null */
    String mediaType(Object headers) {
        Object ct = headers != null ? dyn.call(headers, "getContentType") : null;
        Object type = ct != null ? dyn.call(ct, "getType") : null;
        Object sub = type != null ? dyn.call(ct, "getSubtype") : null;
        return sub != null ? (type + "/" + sub).toLowerCase(Locale.ROOT) : null;
    }

    /** One observation of a codec metric; a {@code Throwable} error is its class name as {@code error.type}. */
    private static void record(CallMetric metric, long nanos, Object error) {
        if (metric != null) {
            metric.record(nanos, error instanceof Throwable ? error.getClass().getName() : null);
        }
    }
}
