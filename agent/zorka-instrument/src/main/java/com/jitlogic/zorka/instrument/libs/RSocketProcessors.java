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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Map;

/** The processors of {@link RSocketModule} that are not tracer or Spy processors. None of them throws. */
final class RSocketProcessors {

    static final String SYSTEM = "rsocket";

    static final String REQUEST_RESPONSE = "request_response";
    static final String REQUEST_STREAM = "request_stream";
    static final String FIRE_AND_FORGET = "fire_and_forget";

    private RSocketProcessors() {
    }

    /** The interaction of a requester publisher or a responder subscriber, from its class; null for others. */
    static String interaction(Object o) {
        if (o instanceof RSocketStash.FireAndForget) {
            return FIRE_AND_FORGET;
        }
        String n = o != null ? o.getClass().getName() : "";
        if (!n.startsWith("io.rsocket.core.")) {
            return null;
        }
        n = n.substring("io.rsocket.core.".length());
        if (n.startsWith("RequestResponse")) {
            return REQUEST_RESPONSE;
        }
        if (n.startsWith("RequestStream")) {
            return REQUEST_STREAM;
        }
        return n.startsWith("FireAndForget") ? FIRE_AND_FORGET : null;
    }

    /**
     * Q1, before the encoder's Span begins: composite encoders only (else the chain stops); route, system, and the
     * per-request {@link RSocketEncoderCarrier.Holder} in {@code CARRIER}.
     */
    static final class EncoderStart implements SpyProcessor {
        private final Dyn dyn;

        EncoderStart(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object enc = r.get("ENC");
            if (enc == null || !Boolean.TRUE.equals(dyn.field(enc, "isComposite"))) {
                return null;
            }
            Object route = dyn.field(enc, "route");
            Object entries = r.get("ENTRIES");
            r.put("RPC_SYSTEM", SYSTEM);
            r.put("RPC_METHOD", route instanceof String ? route : null);
            r.put("CARRIER", new RSocketEncoderCarrier.Holder(enc,
                entries != null && entries == dyn.field(enc, "metadataEntries")));
            return r;
        }
    }

    /**
     * Q1, after {@code asyncInject}: adds the tracing entry; stashes on the thread an encoder that got none (the
     * others are found by the span id of their entry).
     */
    static final class EncoderFlush implements SpyProcessor {
        private final RSocketEncoderCarrier carrier;
        private final RSocketStash stash;

        EncoderFlush(RSocketEncoderCarrier carrier, RSocketStash stash) {
            this.carrier = carrier;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object enc = r.get("ENC");
            Object h = r.get("CARRIER");
            if (enc == null) {
                return r;
            }
            ZipkinTracingEntry z = null;
            if (h instanceof RSocketEncoderCarrier.Holder && ((RSocketEncoderCarrier.Holder) h).encoder == enc) {
                z = carrier.flush((RSocketEncoderCarrier.Holder) h);
            }
            if (z != null) {
                stash.injected(z.spanId(), enc);
            } else {
                stash.encoder.set(enc);
            }
            return r;
        }
    }

    /**
     * Q1 exit: takes the tracing entry out of the encoder again. With {@code failed} (the encoding threw), the encoder
     * is also dropped from the stashes, and the chain goes on to end its Span with the error.
     */
    static final class EncoderDone implements SpyProcessor {
        private final RSocketEncoderCarrier carrier;
        private final RSocketStash stash;
        private final boolean failed;

        EncoderDone(RSocketEncoderCarrier carrier, RSocketStash stash, boolean failed) {
            this.carrier = carrier;
            this.stash = stash;
            this.failed = failed;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object h = r.get("CARRIER");
            RSocketEncoderCarrier.Holder holder = h instanceof RSocketEncoderCarrier.Holder
                ? (RSocketEncoderCarrier.Holder) h : null;
            if (holder != null) {
                carrier.undo(holder);
            }
            if (!failed) {
                return r;
            }
            Object enc = r.get("ENC");
            if (holder != null) {
                stash.takeInjected(holder.addedSpanId);
            }
            if (enc != null && stash.encoder.get() == enc) {
                stash.encoder.remove();
            }
            return r;
        }
    }

    /**
     * Entry of the method that sends a request's first frame ({@code sendFirstPayload}, fire-and-forget
     * {@code subscribe}): the payload in {@code PAYLOAD}, else field {@code payload} of {@code THIS}, is being sent.
     */
    static final class SendOpen implements SpyProcessor {
        private final Dyn dyn;
        private final RSocketStash stash;

        SendOpen(Dyn dyn, RSocketStash stash) {
            this.dyn = dyn;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object p = r.get("PAYLOAD");
            if (p == null) {
                p = dyn.field(r.get("THIS"), "payload");
            }
            RSocketStash.Sending s = new RSocketStash.Sending(p);
            r.put("PREV_SENDING", stash.sending.get());
            r.put("SENDING", s);
            stash.sending.set(s);
            return r;
        }
    }

    /** {@code SendUtils.sendReleasingPayload} exit: notes the frame sent, or its error in {@code ERR}. */
    static final class FrameSent implements SpyProcessor {
        private final RSocketStash stash;

        FrameSent(RSocketStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            RSocketStash.Sending s = stash.sending.get();
            if (s != null && s.payload != null && (r.get("A3") == s.payload || r.get("A4") == s.payload)) {
                Object err = r.get("ERR");
                if (err != null) {
                    s.error = err;
                } else {
                    s.sent = true;
                }
            }
            return r;
        }
    }

    /**
     * Exit of the method that sends a request's first frame: restores the stash. On return without a frame sent, the
     * request failed without a hooked terminal event: {@code ERR} is the send's error, else the termination error
     * of the connection, else unknown; with {@code failuresOnly} a request whose frame went out stops the chain.
     */
    static final class SendClose implements SpyProcessor {
        private final Dyn dyn;
        private final RSocketStash stash;
        private final boolean failuresOnly;

        SendClose(Dyn dyn, RSocketStash stash, boolean failuresOnly) {
            this.dyn = dyn;
            this.stash = stash;
            this.failuresOnly = failuresOnly;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object prev = r.get("PREV_SENDING");
            Object cur = r.get("SENDING");
            if (prev instanceof RSocketStash.Sending) {
                stash.sending.set((RSocketStash.Sending) prev);
            } else {
                stash.sending.remove();
            }
            if (r.get("ERR") != null) {
                return r;
            }
            RSocketStash.Sending s = cur instanceof RSocketStash.Sending ? (RSocketStash.Sending) cur : null;
            if (s != null && s.sent) {
                return failuresOnly ? null : r;
            }
            r.put("ERR", failure(dyn, r.get("THIS"), s));
            return r;
        }
    }

    /**
     * Q2 exit, request-response and stream: a publisher that refused its subscriber in {@code SUB} (its subscriber
     * field holds none or another) failed without a hooked terminal event; {@code ERR} as for {@link SendClose}.
     * Others stop the chain, and so does a publisher whose Span was open before this subscription (a second
     * subscriber while the first request runs: that Span is the first request's).
     */
    static final class RequesterRejected implements SpyProcessor {
        private final Dyn dyn;

        RequesterRejected(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object self = r.get("THIS");
            String interaction = interaction(self);
            String field = REQUEST_RESPONSE.equals(interaction) ? "actual"
                : REQUEST_STREAM.equals(interaction) ? "inboundSubscriber" : null;
            if (field == null || Boolean.TRUE.equals(r.get("WAS_OPEN"))) {
                return null;
            }
            Object sub = r.get("SUB");
            if (sub != null && dyn.field(self, field) == sub) {
                return null;
            }
            r.put("ERR", failure(dyn, self, null));
            return r;
        }
    }

    /**
     * rsocket-core's client ({@code DefaultRSocketClient$FlattingInner}) drops a request it held while connecting:
     * the connection failed ({@code accept} with the error in {@code ERR}) or the request was cancelled
     * ({@code cancel}). The payload it still holds names, by the span id of its tracing entry, the encoder whose Span
     * no requester will take over: in {@code ENC}, taken from the stash. Stops the chain otherwise (no payload held,
     * {@code accept} of a made connection, a request the Module wrote no entry into).
     */
    static final class ClientDropped implements SpyProcessor {
        private final Dyn dyn;
        private final RSocketStash stash;
        private final boolean cancel;

        ClientDropped(Dyn dyn, RSocketStash stash, boolean cancel) {
            this.dyn = dyn;
            this.stash = stash;
            this.cancel = cancel;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            if (!cancel && r.get("ERR") == null) {
                return null;
            }
            Object payload = dyn.field(r.get("THIS"), "payload");
            if (payload == null) {
                return null;
            }
            ZipkinTracingEntry z = RSocketPayloadCarrier.read(dyn, payload).zipkin();
            Object enc = stash.takeInjected(z != null ? z.spanId() : null);
            if (enc == null) {
                return null;
            }
            r.put("ENC", enc);
            return r;
        }
    }

    /** The error of a request that failed before its frame went out (never null). */
    static Object failure(Dyn dyn, Object publisher, RSocketStash.Sending s) {
        if (s != null && s.error != null) {
            return s.error;
        }
        Object t = dyn.field(dyn.field(publisher, "requesterResponderSupport"), "terminationError");
        return t instanceof Throwable ? t : Boolean.TRUE;
    }

    /**
     * Q2: route and interaction of the requester publisher in {@code THIS}, and in {@code WAS_OPEN} whether it already
     * has an open Span; in {@code ENC} the encoder whose Span is
     * this request's (named by the payload's tracing entry, else stashed on this thread; with an open Span and the
     * same route), or null.
     */
    static final class RequesterStart implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final RSocketStash stash;

        RequesterStart(Dyn dyn, Tracer tracer, RSocketStash stash) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object local = RSocketStash.take(stash.encoder);
            Object self = r.get("THIS");
            String interaction = interaction(self);
            if (interaction == null) {
                return null;
            }
            RSocketMetadata md = RSocketPayloadCarrier.read(dyn, dyn.field(self, "payload"));
            Object byId = stash.takeInjected(md.zipkin() != null ? md.zipkin().spanId() : null);
            Object enc = byId != null ? byId : local;
            String route = md.route();
            if (enc != null && (tracer.asyncSpanGet(enc, "rpc.system") == null
                || !same(route, tracer.asyncSpanGet(enc, "rpc.method")))) {
                enc = null;
            }
            r.put("WAS_OPEN", tracer.asyncSpanGet(self, "rpc.system") != null);
            r.put("ENC", enc);
            r.put("RPC_SYSTEM", SYSTEM);
            r.put("RPC_METHOD", route);
            r.put("INTERACTION", interaction);
            return r;
        }

        private static boolean same(String a, Object b) {
            return a == null ? b == null : a.equals(b);
        }
    }

    /**
     * P2: the key of the responder Span in {@code KEY} (the stashed subscriber, else the fire-and-forget dispatch of
     * the thread, once); route and interaction from the payload in {@code PAYLOAD}, whose metadata, read once, goes
     * to {@code MD} for the carrier. Stops the chain without a key.
     */
    static final class ResponderStart implements SpyProcessor {
        private final Dyn dyn;
        private final RSocketStash stash;

        ResponderStart(Dyn dyn, RSocketStash stash) {
            this.dyn = dyn;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object key = RSocketStash.take(stash.subscriber);
            if (key == null) {
                RSocketStash.FireAndForget f = stash.fireAndForget.get();
                if (f != null && !f.begun) {
                    f.begun = true;
                    key = f;
                }
            }
            String interaction = interaction(key);
            if (interaction == null) {
                return null;
            }
            r.put("KEY", key);
            r.put("RPC_SYSTEM", SYSTEM);
            RSocketMetadata md = RSocketPayloadCarrier.read(dyn, r.get("PAYLOAD"));
            r.put("MD", md);
            r.put("RPC_METHOD", md.route());
            r.put("INTERACTION", interaction);
            return r;
        }
    }

    /** P1: stashes the responder subscriber in {@code THIS}. */
    static final class StashSubscriber implements SpyProcessor {
        private final RSocketStash stash;

        StashSubscriber(RSocketStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object s = r.get("THIS");
            if (s != null) {
                stash.subscriber.set(s);
            }
            return r;
        }
    }

    /** End of a request-response or stream dispatch: a subscriber not taken by its dispatch is dropped. */
    static final class ClearSubscriber implements SpyProcessor {
        private final RSocketStash stash;

        ClearSubscriber(RSocketStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            stash.subscriber.remove();
            return r;
        }
    }

    /** Start of a fire-and-forget dispatch. */
    static final class FireAndForgetOpen implements SpyProcessor {
        private final RSocketStash stash;

        FireAndForgetOpen(RSocketStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            stash.fireAndForget.set(new RSocketStash.FireAndForget());
            return r;
        }
    }

    /**
     * End of a fire-and-forget dispatch: its Span's key in {@code KEY}, and in {@code ERR} the error its subscriber
     * saw unless one was thrown. Stops the chain when the dispatch began no Span.
     */
    static final class FireAndForgetClose implements SpyProcessor {
        private final RSocketStash stash;

        FireAndForgetClose(RSocketStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            RSocketStash.FireAndForget f = RSocketStash.take(stash.fireAndForget);
            if (f == null || !f.begun) {
                return null;
            }
            r.put("KEY", f);
            if (r.get("ERR") == null && f.error != null) {
                r.put("ERR", f.error);
            }
            return r;
        }
    }

    /**
     * P3, P4: the Span key of the responder subscriber in {@code THIS}: itself, or for the fire-and-forget subscriber
     * (one shared instance) the dispatch of the thread. With {@code error}, a fire-and-forget subscriber's error is
     * kept for the end of the dispatch and the chain stops.
     */
    static final class ResponderKey implements SpyProcessor {
        private final RSocketStash stash;
        private final boolean error;

        ResponderKey(RSocketStash stash, boolean error) {
            this.stash = stash;
            this.error = error;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object self = r.get("THIS");
            if (FIRE_AND_FORGET.equals(interaction(self))) {
                RSocketStash.FireAndForget f = stash.fireAndForget.get();
                if (f == null || !f.begun) {
                    return null;
                }
                if (error) {
                    Object e = r.get("ERR");
                    f.error = e != null ? e : Boolean.TRUE;
                    return null;
                }
                r.put("KEY", f);
            } else {
                r.put("KEY", self);
            }
            return r;
        }
    }

    /**
     * Before the end of a Span: stops the chain unless the key in {@code keyField} has an open Span of this Module;
     * clears the label fields (they come from the Span); for an error, sets {@code error.type} to the class of the
     * exception in {@code ERR} and marks the record as an error.
     */
    static final class Ending implements SpyProcessor {
        private final Spy spy;
        private final Tracer tracer;
        private final String keyField;

        Ending(Spy spy, Tracer tracer, String keyField) {
            this.spy = spy;
            this.tracer = tracer;
            this.keyField = keyField;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object key = r.get(keyField);
            if (key == null || !SYSTEM.equals(tracer.asyncSpanGet(key, "rpc.system"))) {
                return null;
            }
            r.put(RSocketModule.LABELS[0], null);
            r.put(RSocketModule.LABELS[1], null);
            r.put(RSocketModule.LABELS[2], null);
            Object err = r.get("ERR");
            if (err != null && !Boolean.FALSE.equals(err)) {
                r.put(Spy.ERROR_TYPE, err instanceof Throwable ? err.getClass().getName() : "_OTHER");
                spy.markError(r);
            } else {
                r.put(Spy.ERROR_TYPE, null);
            }
            return r;
        }
    }
}
