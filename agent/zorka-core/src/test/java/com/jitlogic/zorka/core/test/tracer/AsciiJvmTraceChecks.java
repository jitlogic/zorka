package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.DTraceFormatterZJ;
import com.jitlogic.zorka.core.spy.stracer.STraceBufManager;
import com.jitlogic.zorka.core.spy.stracer.STraceHandler;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.common.util.ObjectInspector.get;
import static com.jitlogic.zorka.core.spy.TracerLib.DFK_SERVER;
import static com.jitlogic.zorka.core.spy.TracerLib.DFM_ZIPKIN;
import static org.junit.Assert.*;

/** Run by {@link AsciiJvmTracesUnitTest} in a JVM whose default charset is US-ASCII. */
public class AsciiJvmTraceChecks {

    private static final String TXT = "zażółć😀";

    @Before
    public void checkPlatformCharset() {
        assertEquals(StandardCharsets.US_ASCII, Charset.defaultCharset());
    }

    /** The CBOR text string of {@link #TXT}: one head byte with its UTF-8 length, then the UTF-8 bytes. */
    private static byte[] cborText(String s) {
        byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[utf8.length + 1];
        out[0] = (byte) (0x60 + utf8.length);
        System.arraycopy(utf8, 0, out, 1, utf8.length);
        return out;
    }

    /** Subclass that exposes what the handler wrote, without recording a trace. */
    private static class BytesSTraceHandler extends STraceHandler {
        BytesSTraceHandler() {
            super(false, new STraceBufManager(128, 4), new SymbolRegistry(), null, null);
        }

        byte[] written() {
            return Arrays.copyOf(buffer, bufPos);
        }
    }

    @Test
    public void testSTraceHandlerWritesUtf8() {
        BytesSTraceHandler handler = new BytesSTraceHandler();

        handler.writeString(TXT);

        assertArrayEquals(cborText(TXT), handler.written());
    }

    @Test
    public void testCborDataWriterWritesUtf8() {
        CborDataWriter writer = new CborDataWriter(128, 128);

        writer.writeString(TXT);

        assertArrayEquals(cborText(TXT), writer.toByteArray());
    }

    @Test
    public void testCborDataReaderReadsUtf8() {
        assertEquals(TXT, new CborDataReader(cborText(TXT)).readStr());
    }

    @Test
    public void testDTraceFormatterZJWritesTagsAsUtf8() throws Exception {
        SymbolRegistry symbols = new SymbolRegistry();
        TraceRecord tr = new TraceRecord(null);
        tr.setClassId(symbols.symbolId("some.Class"));
        tr.setMethodId(symbols.symbolId("someMethod"));
        tr.setSignatureId(symbols.symbolId("()V"));
        tr.setTstart(10000L);
        tr.setTstop(20000L);
        TraceMarker tm = new TraceMarker(tr, symbols.symbolId("HTTP"), 142000000L);
        tm.setDstate(new DTraceContext(42L, 24L, 44L, 64L, 14200000L, DFM_ZIPKIN | DFK_SERVER));
        tr.setMarker(tm);
        tr.setAttr(symbols.symbolId("url.path"), TXT);

        List<TraceRecord> records = new ArrayList<TraceRecord>(Collections.singletonList(tr));
        DTraceFormatterZJ formatter = new DTraceFormatterZJ(new ZorkaConfig(), symbols,
                Collections.singletonList("url.path"));

        byte[] bytes = formatter.format(records, 4096, 8192);
        Object json = new JSONReader().read(new String(bytes, StandardCharsets.UTF_8));

        assertEquals(TXT, get(json, "0", "tags", "url.path"));
    }
}
