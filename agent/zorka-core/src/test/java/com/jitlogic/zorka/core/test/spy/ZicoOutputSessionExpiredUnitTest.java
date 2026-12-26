package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.STraceHttpOutput;
import com.jitlogic.zorka.core.spy.output.TraceTransport;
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
 * record the HTTP transport answers that the session is unknown (not that the block failed), logs it at info level,
 * without a stack trace, and the trace outputs send the record again. A later 401 of the same record is no expired
 * session and is logged as an error, and so is the first one when no retry is configured
 * ({@code tracer.net.http.retries = 0}: the record is not sent again). zico never sends 412, which is handled as the
 * first 401 is, every time.
 */
public class ZicoOutputSessionExpiredUnitTest {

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

    /** What the HTTP transport answers for the given reply to a trace block. */
    private static TraceTransport.Answer answerTo(int status, int sends, boolean sessionMayExpire) {
        return new HttpTraceTransport(replying(status, sends)).send(TraceTransport.TRC, "0123456789abcdef", 0L, 0L,
                false, new byte[] { 1 }, 1, sessionMayExpire);
    }

    private static void assertSessionUnknown(TraceTransport.Answer answer, boolean surelyNotStored) {
        assertEquals(TraceTransport.Result.SESSION_UNKNOWN, answer.result());
        assertEquals("surely not stored", surelyNotStored, answer.surelyNotStored());
    }

    private static void assertFailedWithItsLine(int status, boolean sessionMayExpire) {
        try (MetricLogCapture log = new MetricLogCapture()) {
            TraceTransport.Answer answer = answerTo(status, 1, sessionMayExpire);
            assertEquals(TraceTransport.Result.FAILED, answer.result());
            assertFalse(answer.sessionExpired());
            assertEquals("status in the line", 1, log.lines(ZorkaLogLevel.ERROR, "Server error: " + status).size());
            assertEquals("info lines", 0, log.lines(ZorkaLogLevel.INFO, "Session expired").size());
        }
    }

    @Test
    public void status412IsAnUnknownSessionThatIsRefusedWhenSentOnce() {
        TraceTransport.Answer answer = answerTo(412, 1, true);
        assertSessionUnknown(answer, true);
        assertFalse("a 412 does not use up the one expired session", answer.sessionExpired());
    }

    @Test
    public void status412AfterAResendByTheHttpClientIsNotRefused() {
        assertSessionUnknown(answerTo(412, 2, true), false);
    }

    @Test
    public void first401IsAnUnknownSessionThatIsRefusedWhenSentOnce() {
        TraceTransport.Answer answer = answerTo(401, 1, true);
        assertSessionUnknown(answer, true);
        assertTrue(answer.sessionExpired());
    }

    @Test
    public void first401AfterAResendByTheHttpClientIsNotRefused() {
        assertSessionUnknown(answerTo(401, 2, true), false);
    }

    @Test
    public void second401IsAFailure() {
        assertFailedWithItsLine(401, false);
    }

    @Test
    public void otherClientErrorIsAFailure() {
        assertFailedWithItsLine(400, true);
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
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(0), reg,
                new HttpTraceTransport(replying(401, 1)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsErrorOnly(log);
        }
    }

    @Test
    public void straceOutputLogsA401WithoutRetriesAsAnError() throws Exception {
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(0), new SymbolRegistry(),
                new HttpTraceTransport(replying(401, 1)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsErrorOnly(log);
        }
    }

    @Test
    public void ltraceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(), reg,
                new HttpTraceTransport(sessionExpiresOnce(412, traces)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void straceOutputLogsExpiredSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                new HttpTraceTransport(sessionExpiresOnce(412, traces)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void ltraceOutputLogsUnknownSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(), reg,
                new HttpTraceTransport(sessionExpiresOnce(401, traces)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void straceOutputLogsUnknownSessionAtInfoLevelAndResendsTheRecord() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(), new SymbolRegistry(),
                new HttpTraceTransport(sessionExpiresOnce(401, traces)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertLoggedAsExpiredOnlyAndResent(log, traces);
        }
    }

    @Test
    public void ltraceOutputLogsALater401OfTheSameRecordAsAnError() throws Exception {
        SymbolRegistry reg = new SymbolRegistry();
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(2), reg,
                new HttpTraceTransport(replying(401, 1)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(trace(reg));
            assertFirstLoggedAsExpiredAndLaterAsErrors(log);
        }
    }

    @Test
    public void straceOutputLogsALater401OfTheSameRecordAsAnError() throws Exception {
        STraceHttpOutput output = new STraceHttpOutput(new ZorkaConfig(new Properties()), conf(2), new SymbolRegistry(),
                new HttpTraceTransport(replying(401, 1)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            assertFirstLoggedAsExpiredAndLaterAsErrors(log);
        }
    }

    @Test
    public void ltraceOutputTreatsTheFirst401OfEachRecordAsAnExpiredSession() throws Exception {
        List<HttpMessage> traces = new ArrayList<HttpMessage>();
        SymbolRegistry reg = new SymbolRegistry();
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf(), reg,
                new HttpTraceTransport(sessionExpiresBeforeEachRecord(traces)));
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
                new HttpTraceTransport(sessionExpiresBeforeEachRecord(traces)));
        try (MetricLogCapture log = new MetricLogCapture()) {
            output.submit(new STraceBufChunk(0));
            output.submit(new STraceBufChunk(0));
            assertEachRecordLoggedAsExpiredOnly(log, traces);
        }
    }
}
