package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A trace sent to zico: the {@code X-Zorka-Trace-ID} header, by the trace id of the Span's context, and an attribute
 * value that cannot be printed.
 */
public class LTraceOutputTraceIdUnitTest {

    /** Sends the trace and returns the one request that carried it. */
    private static HttpMessage send(SymbolRegistry reg, TraceRecord tr) {
        final List<HttpMessage> requests = new ArrayList<HttpMessage>();
        HttpHandler zico = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                requests.add(message);
                return HttpMessage.RESP(200, "");
            }
        };
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "0");     // submit() sends on the caller's thread
        conf.put("http.retries", "0");
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf, reg,
                new HttpTraceTransport(zico));
        output.submit(tr);

        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        for (HttpMessage req : requests) {
            if (req.getUri().endsWith("/submit/trc")) traces.add(req);
        }
        assertEquals("trace requests", 1, traces.size());
        return traces.get(0);
    }

    /** A trace of one method call with the given trace id. */
    private static TraceRecord trace(SymbolRegistry reg, long traceId1, long traceId2) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(reg.symbolId("com.example.Foo"));
        tr.setMethodId(reg.symbolId("bar"));
        tr.setSignatureId(reg.symbolId("()V"));
        TraceMarker marker = new TraceMarker(tr, reg.symbolId("trace"), 1L);
        marker.setDstate(new DTraceContext(traceId1, traceId2, 0L, 0xb7ad6b7169203331L, 1L, 0));
        tr.setMarker(marker);
        return tr;
    }

    /** Sends one trace with the given trace id and returns the trace id header of the request. */
    private static String traceIdHeader(long traceId1, long traceId2) {
        SymbolRegistry reg = new SymbolRegistry();
        return send(reg, trace(reg, traceId1, traceId2)).getHeader("X-Zorka-Trace-ID");
    }

    @Test
    public void unprintableAttributeIsSentAsErrorText() {
        SymbolRegistry reg = new SymbolRegistry();
        TraceRecord tr = trace(reg, 1L, 0L);
        tr.setAttr(reg.symbolId("hostile"), new GlueFixtures.Hostile());
        tr.setAttr(reg.symbolId("plain"), "plain-value");

        String body = new String(send(reg, tr).getBody(), StandardCharsets.ISO_8859_1);

        assertTrue(body, body.contains("<ERR: hostile>"));
        assertTrue(body, body.contains("plain-value"));
    }

    @Test
    public void sixtyFourBitTraceIdIsSentAs16Digits() {
        assertEquals("00000ac35c9f6413", traceIdHeader(0x00000ac35c9f6413L, 0L));
    }

    @Test
    public void traceIdWithZeroUpperHalfIsSentAs32Digits() {
        assertEquals("0000000000000000463ac35c9f6413ad", traceIdHeader(0L, 0x463ac35c9f6413adL));
    }

    @Test
    public void fullWidthTraceIdIsSentAs32Digits() {
        assertEquals("0af7651916cd43dd8448eb211c80319c", traceIdHeader(0x0af7651916cd43ddL, 0x8448eb211c80319cL));
    }

    @Test
    public void zeroTraceIdSendsNoHeader() {
        assertNull(traceIdHeader(0L, 0L));
    }
}
