package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.STraceHttpOutput;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.jitlogic.zorka.common.tracedata.HttpConstants.HDR_ZORKA_SESSION_RESET;
import static org.junit.Assert.*;

/**
 * An {@code Error} while a record is encoded: the trace outputs to zico go on in a new session, as Symbols that they
 * have marked as sent were in the bytes that are lost.
 */
public class TraceOutputErrorUnitTest {

    private static final String BAD_KEY = "bad.key";

    /** Its {@link #symbolName} throws an {@code Error}, once, for one Symbol. */
    private static class FailingSymbols extends SymbolRegistry {
        volatile int failingId = -1;
        /** Number of requests sent before the failure. */
        volatile int sentBefore = -1;
        final List<HttpMessage> requests = new CopyOnWriteArrayList<HttpMessage>();

        @Override
        public String symbolName(int symbolId) {
            if (symbolId == failingId) {
                failingId = -1;
                sentBefore = requests.size();
                throw new NoClassDefFoundError("no name of symbol " + symbolId);
            }
            return super.symbolName(symbolId);
        }
    }

    /** What a sequence of requests told zico. */
    private static class Sent implements TraceDataProcessor {
        final Set<String> strings = new HashSet<String>();
        final Map<Integer, List<String>> methods = new HashMap<Integer, List<String>>();
        final List<Integer> calls = new ArrayList<Integer>();
        private final Map<Integer, String> names = new HashMap<Integer, String>();

        public void stringRef(int symbolId, String symbol) {
            strings.add(symbol);
            names.put(symbolId, symbol);
        }

        public void methodRef(int symbolId, int classId, int methodId, int signatureId) {
            List<String> method = new ArrayList<String>();
            method.add(names.get(classId));
            method.add(names.get(methodId));
            method.add(names.get(signatureId));
            methods.put(symbolId, method);
        }

        public void traceStart(int pos, long tstart, int methodId) {
            calls.add(methodId);
        }

        public void traceEnd(int pos, long tstop, long calls, int flags) { }
        public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) { }
        public void traceAttr(int attrId, Object attrVal) { }
        public void traceAttr(int ttypeId, int attrId, Object attrVal) { }
        public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                              Map<Integer, Object> attrs) { }
        public void exceptionRef(long excId) { }
    }

    private final FailingSymbols symbols = new FailingSymbols();

    private ZorkaAsyncThread<SymbolicRecord> output;

    @After
    public void tearDown() {
        if (output != null) {
            output.shutdown();
        }
    }

    private HttpHandler zico() {
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                symbols.requests.add(message);
                return HttpMessage.RESP(202, "");
            }
        };
    }

    private static Map<String, String> conf() {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "16");
        conf.put("http.retries", "0");
        return conf;
    }

    /** A Span of one Method Call of the class, with one attribute. */
    private TraceRecord ltrace(String className, String attrKey) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(symbols.symbolId(className));
        tr.setMethodId(symbols.symbolId(className + ".call"));
        tr.setSignatureId(symbols.symbolId(className + "()V"));
        tr.setMarker(new TraceMarker(tr, symbols.symbolId("trace"), 1L));
        tr.markFlag(TraceRecord.TRACE_BEGIN);
        tr.setAttr(symbols.symbolId(attrKey), "value");
        return tr;
    }

    /**
     * As {@link #ltrace}, as a chunk of the format that {@code STraceHttpOutput} reads, which is that of
     * {@code TraceDataWriter}.
     */
    private SymbolicRecord strace(String className, String attrKey) {
        CborDataWriter cbor = new CborDataWriter(1024, 1024);
        TraceDataWriter trace = new TraceDataWriter(cbor);
        trace.traceStart(0, 1L, symbols.methodId(className, className + ".call", className + "()V"));
        trace.traceBegin(1L, symbols.symbolId("trace"), 1L, 0L);
        trace.traceAttr(symbols.symbolId(attrKey), "value");
        trace.traceEnd(0, 2L, 1L, 0);
        STraceBufChunk chunk = new STraceBufChunk(cbor.position());
        System.arraycopy(cbor.getBuf(), 0, chunk.getBuffer(), 0, cbor.position());
        return chunk;
    }

    /** Sends the three records, the second failing with an Error, and checks what follows the failure. */
    private void assertNewSessionAfterAnError(SymbolicRecord first, SymbolicRecord bad, SymbolicRecord good) {
        symbols.failingId = symbols.symbolId(BAD_KEY);
        output.start();

        assertTrue(output.submit(first));
        assertTrue(output.submit(bad));
        assertTrue(output.submit(good));
        output.drain(5000);

        assertTrue("the Error was not thrown", symbols.sentBefore > 0);
        List<HttpMessage> after = symbols.requests.subList(symbols.sentBefore, symbols.requests.size());
        assertEquals("requests after the failure", 2, after.size());
        assertTrue(after.get(0).getUri(), after.get(0).getUri().endsWith("/submit/agd"));
        assertEquals("true", after.get(0).getHeader(HDR_ZORKA_SESSION_RESET));
        assertTrue(after.get(1).getUri(), after.get(1).getUri().endsWith("/submit/trc"));

        Sent sent = new Sent();
        for (HttpMessage request : after) {
            new TraceDataReader(new CborDataReader(request.getBody()), sent).run();
        }
        for (String symbol : new String[]{"Bad", "Bad.call", "Bad()V", BAD_KEY, "trace"}) {
            assertTrue(symbol + " not sent again: " + sent.strings, sent.strings.contains(symbol));
        }
        assertEquals(1, sent.calls.size());
        List<String> method = sent.methods.get(sent.calls.get(0));
        assertNotNull("method not sent again", method);
        assertEquals("[Bad, Bad.call, Bad()V]", method.toString());
    }

    @Test(timeout = 20000)
    public void ltraceOutputStartsANewSessionAfterAnError() {
        output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(), symbols, new HttpTraceTransport(zico()));
        TraceRecord bad = ltrace("Bad", BAD_KEY);

        assertNewSessionAfterAnError(ltrace("First", "key"), bad, ltrace("Bad", BAD_KEY));

        assertFalse("the failed Span may be stored", bad.getMarker().isUnsent(TraceMarker.EXTERNAL));
    }

    @Test(timeout = 20000)
    public void straceOutputStartsANewSessionAfterAnError() {
        output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), symbols, new HttpTraceTransport(zico()));

        assertNewSessionAfterAnError(strace("First", "key"), strace("Bad", BAD_KEY), strace("Bad", BAD_KEY));
    }
}
