package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.core.dyn.DynImpl;
import io.rsocket.Payload;
import io.rsocket.util.ByteBufPayload;
import org.junit.Test;
import org.springframework.messaging.rsocket.Encoders;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.P;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.S;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.T128;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.T64;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.entry;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.routing;
import static com.jitlogic.zorka.instrument.libs.RSocketMetadataUnitTest.zipkin;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** The encoder carrier (requester) and the payload carrier (responder) of the {@code libs/rsocket} Module. */
public class RSocketCarriersUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);
    private final RSocketEncoderCarrier encoderCarrier = new RSocketEncoderCarrier(dyn);
    private final RSocketPayloadCarrier payloadCarrier = new RSocketPayloadCarrier(dyn);

    private static long hex(String s) {
        return Long.parseUnsignedLong(s, 16);
    }

    @Test
    public void theEncoderCarrierReadsAZipkinEntryAndHeaderNamedEntriesTheAppAdded() {
        Map<String, Object> entries = new LinkedHashMap<String, Object>();
        entries.put("message/x.rsocket.tracing-zipkin.v0", zipkin(0xA0, 0, hex(T64), hex(S), 0));
        entries.put("traceparent", "00-" + T128 + "-" + S + "-01");
        entries.put("text/plain", "secret");
        RSocketEncoderCarrier.Holder h = new RSocketEncoderCarrier.Holder(Encoders.composite("echo", entries), true);

        assertEquals(T64, encoderCarrier.get(h, "x-b3-traceid"));
        assertEquals(T64 + "-" + S + "-1", encoderCarrier.get(h, "b3"));
        assertEquals("00-" + T128 + "-" + S + "-01", encoderCarrier.get(h, "traceparent"));
        assertNull(encoderCarrier.get(h, "uber-trace-id"));
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    @Test
    public void theTracerWritesAreCollectedAndFlushedAsOneZipkinEntryThroughTheEncoder() {
        Object enc = Encoders.composite("echo", null);
        RSocketEncoderCarrier.Holder h = new RSocketEncoderCarrier.Holder(enc, true);
        encoderCarrier.set(h, "traceparent", "00-" + T128 + "-" + S + "-01");
        encoderCarrier.set(h, "tracestate", "k=v");

        assertEquals("00-" + T128 + "-" + S + "-01", encoderCarrier.get(h, "traceparent"));
        assertNull(encoderCarrier.get(h, "tracestate"));
        ZipkinTracingEntry z = encoderCarrier.flush(h);
        assertEquals(S, z.spanId());

        RSocketMetadata md = RSocketMetadata.parse(ByteBuffer.wrap(Encoders.encode(enc)));
        assertEquals("echo", md.route());
        assertEquals(T128, md.header("x-b3-traceid"));
        assertEquals(S, md.header("x-b3-spanid"));
        assertEquals("1", md.header("x-b3-sampled"));
        assertEquals(T128, encoderCarrier.get(new RSocketEncoderCarrier.Holder(enc, true), "x-b3-traceid"));
    }

    @Test
    public void anEncoderOfResolvedAsyncValuesIsNotWritten() {
        Object enc = Encoders.composite("echo", null);
        RSocketEncoderCarrier.Holder h = new RSocketEncoderCarrier.Holder(enc, false);
        try {
            encoderCarrier.set(h, "b3", T64 + "-" + S + "-1");
            fail("set must throw");
        } catch (IllegalStateException e) {
            // skipped by the tracer
        }
        assertNull(encoderCarrier.flush(h));
        assertNull(RSocketMetadata.parse(ByteBuffer.wrap(Encoders.encode(enc))).zipkin());
    }

    @Test
    public void thePayloadCarrierAnswersFromTheZipkinEntryAndLeavesRefCountsAlone() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        entry(out, RSocketMetadata.ROUTING_ID, null, routing("echo"));
        entry(out, RSocketMetadata.ZIPKIN_ID, null, zipkin(0x84 | 0x20, 0, hex(T64), hex(S), hex(P)));
        Payload p = ByteBufPayload.create("hi", out.toByteArray());

        assertEquals(T64, payloadCarrier.get(p, "x-b3-traceid"));
        assertEquals(P, payloadCarrier.get(p, "x-b3-parentspanid"));
        assertNull(payloadCarrier.get(p, "traceparent"));
        assertEquals("echo", RSocketPayloadCarrier.read(dyn, p).route());
        assertEquals(1, p.refCnt());
        try {
            payloadCarrier.set(p, "b3", "x");
            fail("set must throw");
        } catch (UnsupportedOperationException e) {
            // read only
        }
    }

    @Test
    public void aReleasedPayloadOrOneWithoutCompositeMetadataHasNoContext() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        entry(out, RSocketMetadata.ZIPKIN_ID, null, zipkin(0xA0, 0, hex(T64), hex(S), 0));
        Payload released = ByteBufPayload.create("hi", out.toByteArray());
        released.release();

        assertNull(payloadCarrier.get(released, "x-b3-traceid"));
        assertNull(payloadCarrier.get(ByteBufPayload.create("hi", null), "x-b3-traceid"));
        assertNull(payloadCarrier.get(ByteBufPayload.create("hi", routing("echo")), "x-b3-traceid"));
        assertNull(RSocketPayloadCarrier.read(dyn, ByteBufPayload.create("hi", routing("echo"))).route());
        assertNull(payloadCarrier.get(null, "b3"));
        assertEquals(0, released.refCnt());
    }
}
