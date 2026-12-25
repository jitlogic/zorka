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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * zico answers 401 when it does not know the session (it was restarted, or the session expired): for the first 401 of a
 * record the output throws {@link CborResendException} (not a generic runtime exception), and the trace outputs log it at
 * info level, without a stack trace, and send the record again. A later 401 of the same record is no expired session and
 * is logged as an error, and so is the first one when no retry is configured ({@code tracer.net.http.retries = 0}: the
 * record is not sent again). zico never sends 412, which is handled as the first 401 is, every time.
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
        return thrownBy(new Probe(replying(status, sends)));
    }

    private static RuntimeException thrownBy(Probe probe) {
        try {
            probe.post();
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
    public void first401ThrowsCborResendExceptionThatIsRefusedWhenSentOnce() {
        RuntimeException e = thrownBy(401, 1);
        assertTrue("CborResendException expected, got " + e, e instanceof CborResendException);
        assertTrue(((CborResendException) e).isRefused());
    }

    @Test
    public void first401AfterAResendByTheHttpClientIsNotRefused() {
        RuntimeException e = thrownBy(401, 2);
        assertTrue("CborResendException expected, got " + e, e instanceof CborResendException);
        assertFalse(((CborResendException) e).isRefused());
    }

    @Test
    public void second401DoesNotThrowCborResendException() {
        Probe probe = new Probe(replying(401, 1));
        thrownBy(probe);
        RuntimeException e = thrownBy(probe);
        assertTrue("some exception expected", e != null);
        assertFalse(e instanceof CborResendException);
        assertTrue("status in the message: " + e.getMessage(), e.getMessage().contains("401"));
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

    /** zico answers the status to the first trace request, then 202 to all others. Records the trace requests seen. */
    private static HttpHandler sessionExpiresOnce(final int status, final List<HttpMessage> traces) {
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if (message.getUri().endsWith("/submit/trc")) {
                    traces.add(message);
                    if (traces.size() == 1) {
                        return HttpMessage.RESP(status, "");
                    }
                }
                return HttpMessage.RESP(202, "");
            }
        };
    }

    /** zico answers 401 to every other trace request, the first one included: the first try of each record. */
    private static HttpHandler sessionExpiresBeforeEachRecord(final List<HttpMessage> traces) {
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if (message.getUri().endsWith("/submit/trc")) {
                    traces.add(message);
                    if (traces.size() % 2 == 1) {
                        return HttpMessage.RESP(401, "");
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

    private static Map<String, String> conf(int retries) {
        Map<String, String> conf = conf();
        conf.put("http.retries", String.valueOf(retries));
        return conf;
    }

    private static void assertFirstLoggedAsExpiredAndLaterAsErrors(MetricLogCapture log) {
        assertEquals("info lines", 1, log.lines(ZorkaLogLevel.INFO, "Session expired. Reauthenticating").size());
        assertEquals("error lines", 2, log.lines(ZorkaLogLevel.ERROR, "Error sending trace record").size());
        assertEquals("stack traces on error lines", 2,
                log.thrown(ZorkaLogLevel.ERROR, "Error sending trace record").size());
    }

    private static void assertEachRecordLoggedAsExpiredOnly(MetricLogCapture log, List<HttpMessage> traces) {
        assertEquals("info lines", 2, log.lines(ZorkaLogLevel.INFO, "Session expired. Reauthenticating").size());
        assertEquals("error lines", 0, log.lines(ZorkaLogLevel.ERROR, "").size());
        assertEquals("trace requests", 4, traces.size());
    }

    private static void assertLoggedAsExpiredOnlyAndResent(MetricLogCapture log, List<HttpMessage> traces) {
        assertEquals("info lines", 1, log.lines(ZorkaLogLevel.INFO, "Session expired. Reauthenticating").size());
        assertEquals("stack traces on info lines", 0, log.thrown(ZorkaLogLevel.INFO, "Session expired").size());
        assertEquals("error lines", 0, log.lines(ZorkaLogLevel.ERROR, "").size());
        assertEquals("trace requests", 2, traces.size());
    }

    private static void assertLoggedAsErrorOnly(MetricLogCapture log) {
        assertEquals("info lines", 0, log.lines(ZorkaLogLevel.INFO, "Session expired").size());
        assertEquals("error lines", 1, log.lines(ZorkaLogLevel.ERROR, "Error sending trace record").size());
        assertEquals("stack traces on error lines", 1,
                log.thrown(ZorkaLogLevel.ERROR, "Error sending trace record").size());
    }

    @Test
    public void ltraceOutputLogsA401WithoutRetriesAsAnError() throws Exception {
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(0), reg,
                replying(401, 1));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsErrorOnly(log);
        }
    }

    @Test
    public void straceOutputLogsA401WithoutRetriesAsAnError() throws Exception {
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(0), new SymbolRegistry(),
                replying(401, 1));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsErrorOnly(log);
        }
    }

    @Test
    public void ltraceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(), reg,
                sessionExpiresOnce(412, traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void straceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                sessionExpiresOnce(412, traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void ltraceOutputLogsUnknownSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(), reg,
                sessionExpiresOnce(401, traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void straceOutputLogsUnknownSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                sessionExpiresOnce(401, traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void ltraceOutputLogsALater401OfTheSameRecordAsAnError() throws Exception {
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(2), reg,
                replying(401, 1));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertFirstLoggedAsExpiredAndLaterAsErrors(log);
        }
    }

    @Test
    public void straceOutputLogsALater401OfTheSameRecordAsAnError() throws Exception {
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(2), new SymbolRegistry(),
                replying(401, 1));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertFirstLoggedAsExpiredAndLaterAsErrors(log);
        }
    }

    @Test
    public void ltraceOutputTreatsTheFirst401OfEachRecordAsAnExpiredSession() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceHttpOutput output = new LTraceHttpOutput(new ZorkaConfig(new Properties()), conf(), reg,
                sessionExpiresBeforeEachRecord(traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            output.submit(trace(reg));
            assertEachRecordLoggedAsExpiredOnly(log, traces);
        }
    }

    @Test
    public void straceOutputTreatsTheFirst401OfEachRecordAsAnExpiredSession() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                sessionExpiresBeforeEachRecord(traces));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            output.submit(new STraceBufChunk(0));
            assertEachRecordLoggedAsExpiredOnly(log, traces);
        }
    }
}
