package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.instrument.libs.GrpcMetadataCarrier;
import io.grpc.Metadata;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** The metadata carrier of the {@code libs/grpc} Module on the fake {@code io.grpc.Metadata}. */
public class GrpcMetadataCarrierUnitTest {

    private final GrpcMetadataCarrier carrier = new GrpcMetadataCarrier();

    private static Metadata.Key<String> key(String name) {
        return Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER);
    }

    @Test
    public void setPutsAnAsciiHeaderThatGetReadsBack() {
        Metadata md = new Metadata();

        carrier.set(md, "traceparent", "00-abc-def-01");

        assertEquals("00-abc-def-01", md.get(key("traceparent")));
        assertEquals("00-abc-def-01", carrier.get(md, "traceparent"));
    }

    @Test
    public void getReturnsTheLastValueAndNullForAnAbsentHeader() {
        Metadata md = new Metadata();
        md.put(key("b3"), "first");
        md.put(key("b3"), "second");

        assertEquals("second", carrier.get(md, "b3"));
        assertNull(carrier.get(md, "traceparent"));
    }

    @Test
    public void setAppendsToAHeaderTheApplicationHolds() {
        Metadata md = new Metadata();
        md.put(key("tracestate"), "app=1");

        carrier.set(md, "tracestate", "zorka=2");

        assertEquals(Arrays.asList("app=1", "zorka=2"), md.all("tracestate"));
    }

    @Test
    public void aClassWithoutKeyThrowsOutOfGetAndSet() {
        HashMap<String, String> notMetadata = new HashMap<String, String>();
        try {
            carrier.get(notMetadata, "traceparent");
            fail("get on a carrier without Metadata.Key");
        } catch (RuntimeException e) {
            // expected
        }
        try {
            carrier.set(notMetadata, "traceparent", "x");
            fail("set on a carrier without Metadata.Key");
        } catch (RuntimeException e) {
            // expected
        }
    }

    @Test
    public void nullCarrierThrows() {
        try {
            carrier.get(null, "traceparent");
            fail("get on null");
        } catch (RuntimeException e) {
            // expected
        }
    }
}
