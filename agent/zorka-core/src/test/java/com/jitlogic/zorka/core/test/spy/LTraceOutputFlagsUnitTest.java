package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;

/** The TRACE_END flags of the chunk sent to zico, of a Span and of the nested Spans too short to be sent on their own. */
public class LTraceOutputFlagsUnitTest {

    private static final long MS = 1000000L;

    /** Flags {@code Tracer.traceBegin} begins a Span with. */
    private static final int BEGIN_FLAGS = TraceMarker.THREAD_NAME_ATTR | TraceMarker.DROP_INTERIM;

    /** Collects the TRACE_END flags, in wire order: the calls of a Method Call end before it. */
    private static class EndFlags implements TraceDataProcessor {
        final List<String> flags = new ArrayList<String>();

        public void traceEnd(int pos, long tstop, long calls, int f) { flags.add(Integer.toHexString(f)); }
        public void stringRef(int symbolId, String symbol) { }
        public void methodRef(int symbolId, int classId, int methodId, int signatureId) { }
        public void traceStart(int pos, long tstart, int methodId) { }
        public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) { }
        public void traceAttr(int attrId, Object attrVal) { }
        public void traceAttr(int ttypeId, int attrId, Object attrVal) { }
        public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                              Map<Integer, Object> attrs) { }
        public void exceptionRef(long excId) { }
    }

    private final SymbolRegistry symbols = new SymbolRegistry();
    private final EndFlags sent = new EndFlags();
    private final List<TraceRecord> submitted = new ArrayList<TraceRecord>();
    private final LTraceHandler tracer = new LTraceHandler(output(), symbols, null);

    /** The HTTP output, sending on the caller's thread; keeps the submitted records and decodes what was sent. */
    private ZorkaSubmitter<SymbolicRecord> output() {
        HttpHandler zico = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if (message.getUri().endsWith("/submit/trc")) {
                    new TraceDataReader(new CborDataReader(message.getBody()), sent).run();
                }
                return HttpMessage.RESP(200, "");
            }
        };
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "0");     // submit() sends on the caller's thread
        conf.put("http.retries", "0");
        final LTraceOutput http = new LTraceOutput(new ZorkaConfig(new Properties()), conf, symbols,
                new HttpTraceTransport(zico));
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord record) {
                submitted.add((TraceRecord) record);
                return http.submit(record);
            }
        };
    }

    private void enter(long tstamp) {
        tracer.traceEnter(symbols.methodId(new SymbolicMethod(symbols.symbolId("com.example.Orders"),
                symbols.symbolId("call"), symbols.symbolId("()V"))), tstamp);
    }

    private void enterSpan(long tstamp, long minimumTime) {
        enter(tstamp);
        tracer.traceBegin(symbols.symbolId("APP"), 1L, BEGIN_FLAGS);
        tracer.setMinimumTraceTime(minimumTime);
    }

    @Test
    public void marksAreSentOnlyOnTheCallThatBeginsASpanAndDropInterimNever() {
        Exception error = new IllegalStateException("out of stock");
        enterSpan(10 * MS, 0);
        enter(11 * MS);
        tracer.traceReturn(13 * MS);

        enterSpan(14 * MS, 500 * MS);           // short, no exception
        enter(15 * MS);
        tracer.traceReturn(17 * MS);
        tracer.traceReturn(18 * MS);

        enterSpan(20 * MS, 500 * MS);           // short, a child call holds the exception
        enter(21 * MS);
        tracer.traceError(error, 23 * MS);
        tracer.traceError(error, 24 * MS);

        enterSpan(25 * MS, 500 * MS);           // short, expected exception
        tracer.markErrorExpected();
        tracer.traceError(error, 28 * MS);

        tracer.traceReturn(30 * MS);

        assertEquals(Arrays.asList(
                "100",                          // call of the sent Span
                "100", "100",                   // short Span without an exception: its call, then its beginning
                "100", "1100",                  // short failed Span
                "4100",                         // short Span with an expected exception
                "2100"), sent.flags);

        assertEquals("one Span sent on its own", 1, submitted.size());
        TraceRecord root = submitted.get(0);
        assertEquals(BEGIN_FLAGS | TraceMarker.SENT_MARK, root.getMarker().getFlags());
        assertEquals(BEGIN_FLAGS, root.getChild(1).getMarker().getFlags());
        assertEquals(BEGIN_FLAGS, root.getChild(2).getMarker().getFlags());
        assertEquals(BEGIN_FLAGS | TraceMarker.EXPECTED_ERROR, root.getChild(3).getMarker().getFlags());
    }
}
