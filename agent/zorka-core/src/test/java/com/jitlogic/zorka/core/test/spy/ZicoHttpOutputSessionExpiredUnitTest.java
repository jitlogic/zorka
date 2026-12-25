package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.cbor.CborResendException;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.LTraceHttpOutput;
import com.jitlogic.zorka.core.spy.output.STraceHttpOutput;
import com.jitlogic.zorka.core.spy.output.ZicoHttpOutput;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * zico answers 412 when the session has expired: the output throws {@link CborResendException} (not a generic runtime
 * exception), and the trace outputs log it at info level, without a stack trace, and send the record again.
 */
public class ZicoHttpOutputSessionExpiredUnitTest {

    /** Exposes {@code send}, which is protected. */
    private static class Probe extends ZicoHttpOutput {
        Probe(HttpHandler zico) {
            super(new ZorkaConfig(new Properties()), new HashMap<String, String>(), new SymbolRegistry(), zico);
        }

        void post() {
            send(new byte[] { 1 }, 1, submitTraceUrl, 0L, 0L, false);
        }

        @Override
        protected void process(List<SymbolicRecord> obj) {
        }
    }

    /** Answers every request with the status; the request counts as sent {@code sends} times, as HttpClient counts. */
    private static HttpHandler replying(final int status, final int sends) {
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                for (int i = 0; i < sends; i++) {
                    message.countSend();
                }
                return HttpMessage.RESP(status, "");
            }
        };
    }

    /** Thrown by {@link Probe#post()} for the given reply, or null when the reply does not throw. */
    private static RuntimeException thrownBy(int status, int sends) {
        try {
            new Probe(replying(status, sends)).post();
            return null;
        } catch (RuntimeException e) {
            return e;
        }
    }

    @Test
    public void status412ThrowsCborResendExceptionThatIsRefusedWhenSentOnce() {
        RuntimeException e = thrownBy(412, 1);
        assertTrue("CborResendException expected, got " + e, e instanceof CborResendException);
        assertTrue(((CborResendException) e).isRefused());
    }

    @Test
    public void status412AfterAResendByTheHttpClientIsNotRefused() {
        RuntimeException e = thrownBy(412, 2);
        assertTrue("CborResendException expected, got " + e, e instanceof CborResendException);
        assertFalse(((CborResendException) e).isRefused());
    }

    @Test
    public void otherClientErrorDoesNotThrowCborResendException() {
        RuntimeException e = thrownBy(400, 1);
        assertTrue("some exception expected", e != null);
        assertFalse(e instanceof CborResendException);
    }

    private static TraceRecord trace(SymbolRegistry reg) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(reg.symbolId("com.example.Foo"));
        tr.setMethodId(reg.symbolId("bar"));
        tr.setSignatureId(reg.symbolId("()V"));
        TraceMarker marker = new TraceMarker(tr, reg.symbolId("trace"), 1L);
        marker.setDstate(new DTraceContext(1L, 0L, 0L, 0xb7ad6b7169203331L, 1L, 0));
        tr.setMarker(marker);
        return tr;
    }

    /** zico answers 412 to the first trace request, then 202 to all others. Returns the trace requests seen. */
    private static HttpHandler sessionExpiresOnce(final List<HttpMessage> traces) {
        final AtomicInteger expired = new AtomicInteger();
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if (message.getUri().endsWith("/submit/trc")) {
                    traces.add(message);
                    if (expired.getAndIncrement() == 0) {
                        return HttpMessage.RESP(412, "");
                    }
                }
                return HttpMessage.RESP(202, "");
            }
        };
    }

    private static Map<String, String> conf() {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "0");     // submit() sends on the caller's thread
        conf.put("http.retries", "1");
        conf.put("http.retry.time", "1");
        return conf;
    }

    private static void assertLoggedAsExpiredOnlyAndResent(MetricLogCapture log, List<HttpMessage> traces) {
        assertEquals("info lines", 1, log.lines(ZorkaLogLevel.INFO, "Session expired. Reauthenticating").size());
        assertEquals("error lines", 0, log.lines(ZorkaLogLevel.ERROR, "Error sending trace record").size());
        assertEquals("trace requests", 2, traces.size());
    }

    @Test
    public void ltraceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(), reg,
                sessionExpiresOnce(traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void straceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                sessionExpiresOnce(traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }
}
