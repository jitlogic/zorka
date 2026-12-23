package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders.NO_CONTEXT;
import static com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders.UNPARSEABLE;
import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

public class TraceContextHeadersUnitTest {

    private static final String TID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SID = "b7ad6b7169203331";

    private static String existing(String... nameValue) {
        Map<String, String> h = new HashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) h.put(nameValue[i], nameValue[i + 1]);
        return TraceContextHeaders.existingLink(new MapCarrierAccess(), h);
    }

    @Test
    public void noContextHeaderIsNoContext() {
        assertNull(NO_CONTEXT);
        assertEquals(NO_CONTEXT, existing("accept", "*/*", "tracestate", "a=b"));
    }

    @Test
    public void traceparentGivesTraceAndSpanIdOfTheHeader() {
        assertEquals(TID + "-" + SID, existing("traceparent", "00-" + TID + "-" + SID + "-01"));
    }

    @Test
    public void singleB3GivesTraceAndSpanId() {
        assertEquals(TID + "-" + SID, existing("b3", TID + "-" + SID + "-1"));
        assertEquals("463ac35c9f6413ad-" + SID, existing("b3", "463ac35c9f6413ad-" + SID + "-1"));
    }

    @Test
    public void singleB3WithoutSamplingStateGivesTraceAndSpanId() {
        assertEquals(TID + "-" + SID, existing("b3", TID + "-" + SID));
        assertEquals("463ac35c9f6413ad-" + SID, existing("b3", "463ac35c9f6413ad-" + SID));
    }

    @Test
    public void singleB3WithSamplingStateAndParentGivesTraceAndSpanId() {
        assertEquals(TID + "-" + SID, existing("b3", TID + "-" + SID + "-d-" + "463ac35c9f6413ad"));
    }

    @Test
    public void multiB3NeedsTraceIdAndSpanId() {
        assertEquals(TID + "-" + SID, existing("x-b3-traceid", TID, "x-b3-spanid", SID));
        assertEquals(UNPARSEABLE, existing("x-b3-traceid", TID));
    }

    @Test
    public void uberGivesTraceAndSpanId() {
        assertEquals(TID + "-" + SID, existing("uber-trace-id", TID + ":" + SID + ":0000000000000000:01"));
    }

    @Test
    public void uberWithParentZeroAndOneDigitFlagsGivesTraceAndSpanId() {
        assertEquals(TID + "-" + SID, existing("uber-trace-id", TID + ":" + SID + ":0:1"));
    }

    @Test
    public void uberIdsWithoutLeadingZerosGiveTraceAndSpanIdAsFound() {
        assertEquals("af7651916cd43dd-7ad6b7169203331",
                existing("uber-trace-id", "af7651916cd43dd:7ad6b7169203331:0:1"));
    }

    @Test
    public void uberUrlEncodedSeparatorsGiveTraceAndSpanId() {
        for (String sep : new String[] { "%3A", "%3a" }) {
            assertEquals(TID + "-" + SID,
                    existing("uber-trace-id", TID + sep + SID + sep + "0000000000000000" + sep + "01"));
        }
    }

    @Test
    public void uberEncodedValueWithMissingFieldOrOtherEscapeIsUnparseable() {
        assertEquals(UNPARSEABLE, existing("uber-trace-id", TID + "%3A" + SID + "%3A0"));
        assertEquals(UNPARSEABLE, existing("uber-trace-id", TID + "%3B" + SID + "%3B0%3B01"));
    }

    @Test
    public void idsAreLowerCased() {
        assertEquals(TID + "-" + SID,
                existing("traceparent", "00-" + TID.toUpperCase() + "-" + SID.toUpperCase() + "-01"));
    }

    @Test
    public void unparseableHeaderIsAContextWithoutLink() {
        assertEquals(UNPARSEABLE, existing("traceparent", "garbage"));
        assertEquals(UNPARSEABLE, existing("b3", "0"));
        assertEquals(UNPARSEABLE, existing("uber-trace-id", "x"));
    }

    @Test
    public void firstHeaderInOrderWins() {
        assertEquals(TID + "-" + SID, existing("uber-trace-id", "1111111111111111:2222222222222222:0000000000000000:01",
                "b3", "3333333333333333-4444444444444444-1", "traceparent", "00-" + TID + "-" + SID + "-01"));
        assertEquals("3333333333333333-4444444444444444", existing("uber-trace-id",
                "1111111111111111:2222222222222222:0000000000000000:01", "b3", "3333333333333333-4444444444444444-1"));
        // an unparseable earlier header still wins: the carrier has a context
        assertEquals(UNPARSEABLE, existing("traceparent", "bad", "b3", "3333333333333333-4444444444444444-1"));
    }

    // ---- Inbound: the remote Span's own context ----

    private static DTraceContext inbound(Map<String, String> baggage, String... nameValue) {
        final Map<String, String> h = new HashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) h.put(nameValue[i], nameValue[i + 1]);
        return TraceContextHeaders.parseInbound(h::get, baggage);
    }

    @Test
    public void inboundTraceparentGivesTheHeaderTraceAndSpanIdWithTracestate() {
        DTraceContext ds = inbound(null, "traceparent", "00-" + TID + "-" + SID + "-01", "tracestate", "a=b");
        assertEquals(TID, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals("a=b", ds.getTraceState());
        assertEquals(DFM_W3C | F_SAMPLE, ds.getFlags());
    }

    @Test
    public void inboundSingleB3GivesTheHeaderTraceAndSpanId() {
        DTraceContext ds = inbound(null, "b3", TID + "-" + SID + "-1");
        assertEquals(TID, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals(DFM_ZIPKIN | F_B3_HDR | F_SAMPLE, ds.getFlags());
    }

    @Test
    public void inboundMultiB3GivesTheHeaderTraceAndSpanId() {
        DTraceContext ds = inbound(null, "x-b3-traceid", TID, "x-b3-spanid", SID, "x-b3-sampled", "1");
        assertEquals(TID, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals(DFM_ZIPKIN | F_SAMPLE, ds.getFlags());
    }

    @Test
    public void inboundUberGivesTheHeaderTraceAndSpanIdAndBaggageOfTheSource() {
        Map<String, String> baggage = new HashMap<String, String>();
        baggage.put("uberctx-user", "bob");
        baggage.put("accept", "*/*");
        DTraceContext ds = inbound(baggage, "uber-trace-id", TID + ":" + SID + ":0000000000000000:01");
        assertEquals(TID, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals("bob", ds.getBaggage().get("user"));
        assertEquals(1, ds.getBaggage().size());
        assertEquals(DJM_JAEGER | F_SAMPLE, ds.getFlags());
    }

    /** A 64-bit trace id left-padded to 128 bits. */
    private static final String PADDED = "0000000000000000463ac35c9f6413ad";

    private static void assertPadded(DTraceContext ds) {
        assertNotNull(ds);
        assertEquals(PADDED, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
    }

    @Test
    public void inboundTraceparentWithZeroUpperHalfIsContinued() {
        assertPadded(inbound(null, "traceparent", "00-" + PADDED + "-" + SID + "-01"));
    }

    @Test
    public void inboundSingleB3WithZeroUpperHalfIsContinued() {
        assertPadded(inbound(null, "b3", PADDED + "-" + SID + "-1"));
    }

    @Test
    public void inboundMultiB3WithZeroUpperHalfIsContinued() {
        assertPadded(inbound(null, "x-b3-traceid", PADDED, "x-b3-spanid", SID));
    }

    @Test
    public void inboundUberWithZeroUpperHalfIsContinued() {
        assertPadded(inbound(null, "uber-trace-id", PADDED + ":" + SID + ":0000000000000000:01"));
    }

    @Test
    public void inboundAllZeroTraceIdIsNoContext() {
        String zero32 = "00000000000000000000000000000000", zero16 = "0000000000000000";
        assertNull(inbound(null, "traceparent", "00-" + zero32 + "-" + SID + "-01"));
        for (String zero : new String[] { zero32, zero16 }) {
            assertNull(inbound(null, "b3", zero + "-" + SID + "-1"));
            assertNull(inbound(null, "x-b3-traceid", zero, "x-b3-spanid", SID));
            assertNull(inbound(null, "uber-trace-id", zero + ":" + SID + ":0000000000000000:01"));
        }
    }

    @Test
    public void inboundWithoutContextOrUnparseableIsNull() {
        assertNull(inbound(null, "accept", "*/*"));
        assertNull(inbound(null, "traceparent", "garbage"));
    }

    // ---- Inbound: uber-trace-id as parseJaeger reads it ----

    private static DTraceContext jaeger(String uber) {
        return TraceContextHeaders.parseJaeger(uber);
    }

    @Test
    public void jaegerRootWithParentZeroAndTwoDigitFlagsParses() {
        DTraceContext ds = jaeger(TID + ":" + SID + ":0:01");
        assertEquals(TID, ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals(0, ds.getParentId());
        assertEquals(DJM_JAEGER | F_SAMPLE, ds.getFlags());
    }

    @Test
    public void jaeger16HexTraceIdWithParentZeroParses() {
        DTraceContext ds = jaeger("463ac35c9f6413ad:" + SID + ":0:01");
        assertEquals("463ac35c9f6413ad", ds.getTraceIdHex());
        assertEquals(SID, ds.getSpanIdHex());
        assertEquals(0, ds.getParentId());
    }

    @Test
    public void jaegerSixteenHexParentParses() {
        DTraceContext ds = jaeger(TID + ":" + SID + ":463ac35c9f6413ad:01");
        assertEquals(0x463ac35c9f6413adL, ds.getParentId());
        assertEquals(SID, ds.getSpanIdHex());
    }

    @Test
    public void jaegerIdsWithoutLeadingZerosArePadded() {
        DTraceContext ds = jaeger("af7651916cd43dd:7ad6b7169203331:abc:01");
        assertEquals("0af7651916cd43dd", ds.getTraceIdHex());
        assertEquals("07ad6b7169203331", ds.getSpanIdHex());
        assertEquals(0xabcL, ds.getParentId());
    }

    @Test
    public void jaegerThirtyOneHexTraceIdIsPaddedTo128Bits() {
        DTraceContext ds = jaeger("af7651916cd43dd8448eb211c80319c:" + SID + ":0:01");
        assertEquals(TID, ds.getTraceIdHex());
    }

    @Test
    public void jaegerFifteenHexSpanIdIsPadded() {
        DTraceContext ds = jaeger(TID + ":7ad6b7169203331:0:01");
        assertEquals("07ad6b7169203331", ds.getSpanIdHex());
    }

    @Test
    public void jaegerOneDigitFlagsGiveSamplingDebugAndDrop() {
        assertEquals(DJM_JAEGER | F_SAMPLE, jaeger(TID + ":" + SID + ":0:1").getFlags());
        assertTrue(jaeger(TID + ":" + SID + ":0:0").hasFlags(F_DROP));
        assertTrue(jaeger(TID + ":" + SID + ":0:3").hasFlags(F_DEBUG));
    }

    @Test
    public void jaegerInvalidIdsOrFlagsGiveNull() {
        assertNull(jaeger("0" + TID + ":" + SID + ":0:01"));
        assertNull(jaeger(TID + ":0" + SID + ":0:01"));
        assertNull(jaeger(TID + ":" + SID + ":00000000000000000:01"));
        assertNull(jaeger(TID + "::0:01"));
        assertNull(jaeger(TID + ":" + SID + ":0:001"));
        assertNull(jaeger("0:" + SID + ":0:01"));
    }

    @Test
    public void jaegerUrlEncodedSeparatorsParseAsPlain() {
        for (String sep : new String[] { "%3A", "%3a" }) {
            DTraceContext ds = jaeger(TID + sep + SID + sep + "0" + sep + "1");
            assertNotNull(ds);
            assertEquals(TID, ds.getTraceIdHex());
            assertEquals(SID, ds.getSpanIdHex());
            assertEquals(0, ds.getParentId());
            assertEquals(DJM_JAEGER | F_SAMPLE, ds.getFlags());
        }
    }

    @Test
    public void jaegerUrlEncodedSeparatorsWithSixteenHexParentParse() {
        for (String sep : new String[] { "%3A", "%3a" }) {
            DTraceContext ds = jaeger(TID + sep + SID + sep + "463ac35c9f6413ad" + sep + "01");
            assertNotNull(ds);
            assertEquals(TID, ds.getTraceIdHex());
            assertEquals(SID, ds.getSpanIdHex());
            assertEquals(0x463ac35c9f6413adL, ds.getParentId());
            assertEquals(DJM_JAEGER | F_SAMPLE, ds.getFlags());
        }
    }

    @Test
    public void jaegerEncodedValueWithMissingFieldOrOtherEscapeIsNull() {
        assertNull(jaeger(TID + "%3A" + SID + "%3A0"));
        assertNull(jaeger(TID + "%3B" + SID + "%3B0%3B01"));
    }

    @Test
    public void inboundLooksAtB3BeforeUberBeforeTraceparent() {
        DTraceContext ds = inbound(null, "traceparent", "00-" + TID + "-" + SID + "-01",
                "uber-trace-id", "1111111111111111:2222222222222222:0000000000000000:01",
                "b3", "3333333333333333-4444444444444444-1");
        assertEquals("4444444444444444", ds.getSpanIdHex());
        ds = inbound(null, "traceparent", "00-" + TID + "-" + SID + "-01",
                "uber-trace-id", "1111111111111111:2222222222222222:0000000000000000:01");
        assertEquals("2222222222222222", ds.getSpanIdHex());
    }

    // ---- Ids as hex: what parses, and what is written back ----

    private static DTraceContext multi(String tid, String sid, String pid) {
        return TraceContextHeaders.dtrace(tid, sid, pid, DFM_ZIPKIN);
    }

    private static final String TOP = "ffffffffffffffff", ONE = "0000000000000001";

    @Test
    public void idsOfBothWidthsParseWithLeadingZerosAndTheTopBit() {
        DTraceContext ds = inbound(null, "x-b3-traceid", TOP, "x-b3-spanid", ONE, "x-b3-parentspanid", "8000000000000000");
        assertEquals(-1L, ds.getTraceId1());
        assertEquals(0L, ds.getTraceId2());
        assertEquals(1L, ds.getSpanId());
        assertEquals(Long.MIN_VALUE, ds.getParentId());

        ds = inbound(null, "x-b3-traceid", ONE + TOP, "x-b3-spanid", "000000000000000f");
        assertEquals(1L, ds.getTraceId1());
        assertEquals(-1L, ds.getTraceId2());
        assertEquals(15L, ds.getSpanId());
        assertEquals(0L, ds.getParentId());
    }

    @Test
    public void upperAndMixedCaseIdsParse() {
        for (String tid : new String[] { TID.toUpperCase(), "0Af7651916Cd43dD8448Eb211c80319C" }) {
            DTraceContext ds = inbound(null, "x-b3-traceid", tid, "x-b3-spanid", SID.toUpperCase(),
                    "x-b3-parentspanid", "00F067aa0ba902B7");
            assertEquals(TID, ds.getTraceIdHex());
            assertEquals(SID, ds.getSpanIdHex());
            assertEquals("00f067aa0ba902b7", ds.getParentIdHex());
        }
    }

    /** Values of 16 characters' width that are not 16 ASCII hex digits. */
    private static final String[] NOT_IDS = {
            "", "463ac35c9f6413a", "463ac35c9f6413ad0", "463ac35c9f6413ag", "g63ac35c9f6413ad",
            "-63ac35c9f6413ad", "+63ac35c9f6413ad", "463ac35c 9f6413a", "463ac35c9f6413a ", " 463ac35c9f6413a",
            "463ac35c9f6413a\uff11", "463ac35c9f6413a\uff41", "463ac35c9f6413a\u0661", "463ac35c9f6413a:",
            "463ac35c9f6413a@", "463ac35c9f6413a`", "463ac35c9f6413a/", "463ac35c9f6413aG" };

    @Test
    public void invalidTraceIdsAreNoContext() {
        for (String bad : NOT_IDS) {
            assertNull(bad, multi(bad, SID, null));
            if (!bad.isEmpty()) { // 16 digits next to nothing would be a 64-bit id
                assertNull(bad, multi(bad + TOP, SID, null));
                assertNull(bad, multi(TOP + bad, SID, null));
            }
        }
        assertNull(multi(TID.substring(1), SID, null));
        assertNull(multi(TID + "0", SID, null));
        assertNull(multi(null, SID, null));
    }

    @Test
    public void invalidSpanOrParentIdIsZeroAndLeavesTheOthers() {
        for (String bad : NOT_IDS) {
            DTraceContext ds = multi(TID, bad, ONE);
            assertEquals(bad, TID, ds.getTraceIdHex());
            assertEquals(bad, 0L, ds.getSpanId());
            assertEquals(bad, 1L, ds.getParentId());

            ds = multi(TID, SID, bad);
            assertEquals(bad, SID, ds.getSpanIdHex());
            assertEquals(bad, 0L, ds.getParentId());
        }
        assertEquals(0L, multi(TID, TID, null).getSpanId());
    }

    @Test
    public void writtenHeadersParseBackToTheSameContext() {
        int[] modes = { DFM_ZIPKIN, DFM_ZIPKIN | F_B3_HDR, DJM_JAEGER, DFM_W3C };
        long[][] traceIds = { { 0x463ac35c9f6413adL, 0 }, { 1, -1 }, { Long.MIN_VALUE, 15 }, { 0, 1 } };
        for (int mode : modes) {
            for (long[] tid : traceIds) {
                DTraceContext out = new DTraceContext(tid[0], tid[1], mode == DFM_W3C ? 0 : 0x0f, -2L,
                        System.currentTimeMillis(), mode | F_SAMPLE);
                Map<String, Object> written = new HashMap<String, Object>();
                TraceContextHeaders.format(out, written);
                DTraceContext in = TraceContextHeaders.parseInbound(k -> (String) written.get(k), null);

                String what = mode + " " + written;
                assertEquals(what, out.getTraceIdHex(), in.getTraceIdHex());
                assertEquals(what, out.getSpanId(), in.getSpanId());
                assertEquals(what, out.getParentId(), in.getParentId());
                assertEquals(what, mode | F_SAMPLE, in.getFlags());
            }
        }
    }

    @Test
    public void traceparentWithZeroLowerHalfIsWrittenWith32DigitsAsReceived() {
        String header = "00-463ac35c9f6413ad0000000000000000-b7ad6b7169203331-01";
        Map<String, Object> written = new HashMap<String, Object>();
        TraceContextHeaders.format(inbound(null, "traceparent", header), written);
        assertEquals(header, written.get("traceparent"));
    }

    @Test
    public void flagsAreWrittenWithTwoDigits() {
        Map<String, Object> written = new HashMap<String, Object>();
        TraceContextHeaders.format(new DTraceContext(1, 0, 0, 2, 0, DFM_W3C | F_SAMPLE), written);
        assertEquals("00-" + ONE + "0000000000000000-0000000000000002-" + String.format("%02x", (DFM_W3C | F_SAMPLE) & 0xff),
                written.get("traceparent"));

        written.clear();
        TraceContextHeaders.format(new DTraceContext(1, 0, 0, 2, 0, DJM_JAEGER | F_SAMPLE | F_DEBUG), written);
        int flags = ((DJM_JAEGER | F_SAMPLE | F_DEBUG) & 0xff) | 0x02;
        assertEquals(ONE + ":0000000000000002:0:" + String.format("%02x", flags), written.get("uber-trace-id"));
    }

    // ---- Output of a context without a trace id --------------------------------------------------------------

    private static Map<String, Object> formatted(int flags) {
        DTraceContext ds = new DTraceContext(0, 0, 0, 0x2222222222222222L, 1L, flags);
        ds.setTraceState("k=v");
        ds.getBaggage().put("user", "bob");
        Map<String, Object> out = new HashMap<String, Object>();
        TraceContextHeaders.format(ds, out);
        return out;
    }

    @Test
    public void contextWithoutATraceIdWritesNothing() {
        for (int mode : new int[] { DFM_ZIPKIN, DFM_W3C, DJM_JAEGER }) {
            assertEquals(Collections.emptyMap(), formatted(mode | F_DROP));
            assertEquals(Collections.emptyMap(), formatted(mode | F_SAMPLE));
        }
    }

    @Test
    public void contextWithoutATraceIdInTheSingleHeaderFormWritesB3Zero() {
        for (int flags : new int[] { F_DROP, F_SAMPLE, 0 }) {
            assertEquals(Collections.singletonMap("b3", "0"), formatted(DFM_ZIPKIN | F_B3_HDR | flags));
        }
    }
}
