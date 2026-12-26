package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.STraceHttpOutput;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * What the trace outputs to zico do for each reply: the requests (path, headers, body bytes), the log lines and the
 * "unsent" mark of the Span.
 * <p/>
 * A run is written as a journal, in the order in which things happen:
 * <ul>
 * <li>{@code A}: the request with symbols and methods, {@code T}: the request with the trace, both exactly as expected;
 * any other request is written out in full;</li>
 * <li>{@code I}: "Session expired" at INFO; {@code E[x: y]}: "Error sending trace record" at ERROR with the stack trace
 * of the throwable of simple name x and message y; {@code wN}: a wait of N ms before the next attempt;</li>
 * <li>{@code unsent}: at the end, the Span was marked as unsent.</li>
 * </ul>
 */
public class ZicoOutputRepliesUnitTest {

    private static final String LOG_PACKAGE = "com.jitlogic.zorka.core.spy.output";

    private static final long ID1 = 0x0af7651916cd43ddL, ID2 = 0x8448eb211c80319cL;

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";

    /** The blocks of {@link #record}, taken from the output as it was before its HTTP part was moved out. */
    private static final String LTRACE_AGD = "c182016f636f6d2e6578616d706c652e466f6fc1820263626172c1820363282956"
            + "c28401010203c18204657472616365c182056375726c";
    private static final String LTRACE_TRC = "c39f186401c58401043b4852948e96dfccce1b1122334455667788"
            + "c68205642f666f6fc48218c801ff";

    /** The blocks of {@link #chunk}. */
    private static final String STRACE_AGD = "c182016f636f6d2e6578616d706c652e466f6fc1820263626172c1820363282956"
            + "c28401010203";
    private static final String STRACE_TRC = "c39f186401c48218c801ff";

    private static final String E401 = "E[RefusedException: Server error: 401 /agent/submit/trc]";
    private static final String E401_RESENT = "E[ZorkaRuntimeException: Server error: 401 /agent/submit/trc]";
    private static final String E401_AGD = "E[RefusedException: Server error: 401 /agent/submit/agd]";
    private static final String E500 = "E[RefusedException: Server error: 500 /agent/submit/trc]";
    private static final String E502 = "E[ZorkaRuntimeException: Server error: 502 /agent/submit/trc]";

    private final List<String> journal = new ArrayList<String>();

    private ZorkaTrapper previous;

    @Before
    public void captureLog() {
        final Thread test = Thread.currentThread();
        logLevel("DEBUG");
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                if (Thread.currentThread() == test) {
                    logged(level, ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]), e);
                }
            }
        });
    }

    @After
    public void restoreLog() {
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
        ZorkaLoggerFactory.getInstance().configure(new Properties());
    }

    private static void logLevel(String level) {
        Properties props = new Properties();
        props.setProperty("log." + LOG_PACKAGE, level);
        ZorkaLoggerFactory.getInstance().configure(props);
    }

    private void logged(ZorkaLogLevel level, String msg, Throwable e) {
        String start = "Error sending trace record: ", end = ". Resetting connection.";
        if (level == ZorkaLogLevel.INFO && e == null && msg.equals("Session expired. Reauthenticating ...")) {
            journal.add("I");
        } else if (level == ZorkaLogLevel.ERROR && e != null && msg.equals(start + e + end)) {
            // the message of a NullPointerException is made by the JVM
            journal.add("E[" + e.getClass().getSimpleName()
                    + (e instanceof NullPointerException ? "" : ": " + e.getMessage()) + "]");
        } else if (level == ZorkaLogLevel.DEBUG && e == null && msg.startsWith("Will retry (wait=")) {
            journal.add("w" + msg.substring("Will retry (wait=".length(), msg.length() - 1));
        } else if (level == ZorkaLogLevel.TRACE) {
            if (!msg.startsWith("Submitting: ")) {
                journal.add(msg);
            }
        } else if (!msg.equals("Resetting state ...") && !msg.startsWith("Trace output queue length")) {
            journal.add(level + " " + msg);
        }
    }

    /** One reply to one request. */
    private interface Reply {
        HttpMessage to(HttpMessage request);
    }

    /** A reply with a status; the request counts as sent {@code sends} times, as HttpClient counts. */
    private static Reply status(final int status, final int sends) {
        return new Reply() {
            @Override
            public HttpMessage to(HttpMessage request) {
                for (int i = 0; i < sends; i++) {
                    request.countSend();
                }
                return HttpMessage.RESP(status, "");
            }
        };
    }

    private static Reply status(int status) {
        return status(status, 1);
    }

    /** The handler throws after the request was written {@code sends} times. */
    private static Reply failure(final RuntimeException e, final int sends) {
        return new Reply() {
            @Override
            public HttpMessage to(HttpMessage request) {
                for (int i = 0; i < sends; i++) {
                    request.countSend();
                }
                throw e;
            }
        };
    }

    private static final Reply NO_REPLY = new Reply() {
        @Override
        public HttpMessage to(HttpMessage request) {
            return null;
        }
    };

    /**
     * zico: answers the requests of each path with the given replies and then with the last one, 202 unless told
     * otherwise, and writes each request into the journal as it was when it came.
     */
    private final class Zico implements HttpHandler {

        private final String agdBody, trcBody, traceId;
        private final LinkedList<Reply> agd = new LinkedList<Reply>(), trc = new LinkedList<Reply>();
        private Reply agdThen = status(202), trcThen = status(202);
        private String sessionId;

        Zico(String agdBody, String trcBody, String traceId) {
            this.agdBody = agdBody;
            this.trcBody = trcBody;
            this.traceId = traceId;
        }

        Zico agd(Reply... replies) {
            agd.addAll(Arrays.asList(replies));
            return this;
        }

        Zico trc(Reply... replies) {
            trc.addAll(Arrays.asList(replies));
            return this;
        }

        Zico trcAlways(Reply reply) {
            trcThen = reply;
            return this;
        }

        @Override
        public HttpMessage handle(HttpMessage request) {
            boolean trace = request.getUri().endsWith("/trc");
            String headers = request.getHeaders().toString();
            if (sessionId == null) {
                sessionId = request.getHeader("X-Zorka-Session-ID");
                assertTrue(sessionId, sessionId.matches("[0-9a-f]{16}"));
            }
            String got = request.getMethod() + " " + request.getUri() + " " + headers.replace(sessionId, "S")
                    + " " + ZorkaUtil.hex(request.getBody());
            journal.add(got.equals(agdRequest()) ? "A" : got.equals(trcRequest()) ? "T" : got);
            LinkedList<Reply> replies = trace ? trc : agd;
            return (replies.isEmpty() ? (trace ? trcThen : agdThen) : replies.removeFirst()).to(request);
        }

        private String agdRequest() {
            return "POST /agent/submit/agd {Content-Type=[application/zorka+cbor+v1], X-Zorka-Session-ID=[S], "
                    + "X-Zorka-Session-Reset=[true]} " + agdBody;
        }

        private String trcRequest() {
            return "POST /agent/submit/trc {Content-Type=[application/zorka+cbor+v1], X-Zorka-Session-ID=[S], "
                    + "X-Zorka-Session-Reset=[false], X-Zorka-Trace-ID=[" + traceId + "]} " + trcBody;
        }
    }

    private Zico zico() {
        return new Zico(LTRACE_AGD, LTRACE_TRC, TRACE_ID);
    }

    /** The one place that builds an output: a move of the code changes only this. */
    private static ZorkaAsyncThread<SymbolicRecord> output(boolean local, int retries, SymbolRegistry reg,
                                                           HttpHandler zico) {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "0");     // submit() sends on the caller's thread
        conf.put("http.retries", String.valueOf(retries));
        conf.put("http.retry.time", "1");
        ZorkaConfig config = new ZorkaConfig(new Properties());
        HttpTraceTransport transport = new HttpTraceTransport(zico);
        return local ? new LTraceOutput(config, conf, reg, transport) : new STraceHttpOutput(config, conf, reg, transport);
    }

    private static TraceRecord record(SymbolRegistry reg) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(reg.symbolId("com.example.Foo"));
        tr.setMethodId(reg.symbolId("bar"));
        tr.setSignatureId(reg.symbolId("()V"));
        TraceMarker marker = new TraceMarker(tr, reg.symbolId("trace"), 1L);
        marker.setDstate(new DTraceContext(ID1, ID2, 0x1122334455667788L, 0xb7ad6b7169203331L, 1L, 0));
        tr.setMarker(marker);
        tr.markFlag(TraceRecord.TRACE_BEGIN);
        tr.setTstart(100L);
        tr.setTstop(200L);
        tr.setCalls(1L);
        tr.setAttr(reg.symbolId("url"), "/foo");
        return tr;
    }

    /** Sends {@link #record} with the Local Tracer's output and returns the journal. */
    private String send(int retries, Zico zico) {
        return send(retries, zico, new SymbolRegistry());
    }

    private String send(int retries, Zico zico, SymbolRegistry reg) {
        ZorkaAsyncThread<SymbolicRecord> output = output(true, retries, reg, zico);
        TraceRecord tr = record(reg);
        journal.clear();
        output.submit(tr);
        return String.join(" ", journal) + (tr.getMarker().isUnsent(TraceMarker.EXTERNAL) ? " unsent" : "");
    }

    /** The journal of a record whose every attempt goes the same way. */
    private static String everyAttempt(int retries, String attempt) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= retries; i++) {
            sb.append(i > 0 ? " " : "").append(attempt).append(" w").append(1 << i);
        }
        return sb.toString();
    }

    @Test
    public void storedAtOnce() {
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals("A T", send(retries, zico()));
        }
    }

    @Test
    public void a401Once() {
        assertEquals("A T " + E401 + " w1 unsent", send(0, zico().trc(status(401))));
        assertEquals("A T I w1 A T", send(1, zico().trc(status(401))));
        assertEquals("A T I w1 A T", send(2, zico().trc(status(401))));
    }

    @Test
    public void a401Twice() {
        assertEquals("A T " + E401 + " w1 unsent", send(0, zico().trc(status(401), status(401))));
        assertEquals("A T I w1 A T " + E401 + " w2 unsent", send(1, zico().trc(status(401), status(401))));
        assertEquals("A T I w1 A T " + E401 + " w2 A T", send(2, zico().trc(status(401), status(401))));
    }

    @Test
    public void a401AfterTheHttpClientSentTheRequestAgain() {
        assertEquals("A T " + E401_RESENT + " w1", send(0, zico().trcAlways(status(401, 2))));
        assertEquals("A T I w1 A T " + E401_RESENT + " w2", send(1, zico().trcAlways(status(401, 2))));
        assertEquals("A T I w1 A T " + E401_RESENT + " w2 A T " + E401_RESENT + " w4",
                send(2, zico().trcAlways(status(401, 2))));
    }

    @Test
    public void a401ForSymbolsUsesUpTheOneExpiredSessionOfTheRecord() {
        assertEquals("A " + E401_AGD + " w1 unsent", send(0, zico().agd(status(401)).trc(status(401))));
        assertEquals("A I w1 A T " + E401 + " w2 unsent", send(1, zico().agd(status(401)).trc(status(401))));
        assertEquals("A I w1 A T " + E401 + " w2 A T", send(2, zico().agd(status(401)).trc(status(401))));
    }

    @Test
    public void onlyADoubtfulAnswerForTheTraceCanHaveStoredIt() {
        assertEquals("A E[ZorkaRuntimeException: Server error: 502 /agent/submit/agd] w1 unsent",
                send(0, zico().agd(status(502))));
    }

    @Test
    public void a412EveryTime() {
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T I") + " unsent", send(retries, zico().trcAlways(status(412))));
        }
    }

    @Test
    public void a412DoesNotUseUpTheOneExpiredSessionOfTheRecord() {
        assertEquals("A T I w1 unsent", send(0, zico().trc(status(412), status(401))));
        assertEquals("A T I w1 A T I w2 unsent", send(1, zico().trc(status(412), status(401))));
        assertEquals("A T I w1 A T I w2 A T", send(2, zico().trc(status(412), status(401))));
    }

    @Test
    public void a500IsSurelyNotStored() {
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T " + E500) + " unsent",
                    send(retries, zico().trcAlways(status(500))));
        }
    }

    @Test
    public void noConnectionIsSurelyNotStored() {
        Reply reply = failure(new HttpException("no connection"), 0);
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T E[RefusedException: no connection]") + " unsent",
                    send(retries, zico().trcAlways(reply)));
        }
    }

    @Test
    public void a502MayHaveBeenStored() {
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T " + E502), send(retries, zico().trcAlways(status(502))));
        }
    }

    @Test
    public void aConnectionCutAfterTheRequestMayHaveBeenStored() {
        Reply reply = failure(new HttpException("cut"), 1);
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T E[HttpException: cut]"), send(retries, zico().trcAlways(reply)));
        }
    }

    @Test
    public void anotherExceptionOfTheHandlerMayHaveBeenStored() {
        Reply reply = failure(new IllegalStateException("broken"), 0);
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T E[IllegalStateException: broken]"),
                    send(retries, zico().trcAlways(reply)));
        }
    }

    @Test
    public void noReplyMayHaveBeenStored() {
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "A T E[NullPointerException]"),
                    send(retries, zico().trcAlways(NO_REPLY)));
        }
    }

    @Test
    public void oneAttemptWithoutAClearAnswerIsEnough() {
        assertEquals("A T " + E502 + " w1 A T " + E500 + " w2", send(1, zico().trc(status(502), status(500))));
    }

    @Test
    public void aFailureOfTheEncodingSendsNothing() {
        SymbolRegistry broken = new SymbolRegistry() {
            @Override
            public String symbolName(int symbolId) {
                throw new IllegalStateException("no symbol");
            }
        };
        for (int retries = 0; retries <= 2; retries++) {
            assertEquals(everyAttempt(retries, "E[IllegalStateException: no symbol]") + " unsent",
                    send(retries, zico(), broken));
        }
    }

    @Test
    public void linesAtTraceLevel() {
        logLevel("TRACE");
        assertEquals("A Submitted: /agent/submit/agd : 00000000000000000000000000000000 "
                        + "T Submitted: /agent/submit/trc : " + TRACE_ID, send(0, zico()));
        byte[] body = ZorkaUtil.hex(LTRACE_TRC);
        assertEquals("A Submitted: /agent/submit/agd : 00000000000000000000000000000000 T "
                        + "ERROR at send(): uri=/agent/submit/trc, status=500, data=" + LTRACE_TRC + ": "
                        + new String(body) + " " + E500 + " w1 unsent",
                send(0, zico().trc(status(500))));
    }

    /** A chunk of the Streaming Tracer, in a buffer longer than the chunk. */
    private static STraceBufChunk chunk(SymbolRegistry reg) {
        STraceBufChunk chunk = new STraceBufChunk(256);
        CborDataWriter writer = new CborDataWriter(chunk.getBuffer());
        TraceDataWriter trace = new TraceDataWriter(writer);
        trace.traceStart(0, 100L, reg.methodId("com.example.Foo", "bar", "()V"));
        trace.traceEnd(0, 200L, 1L, 0);
        chunk.setPosition(writer.position());
        chunk.setTraceId1(ID1);
        chunk.setTraceId2(ID2);
        return chunk;
    }

    private String sendChunk(int retries, Zico zico) {
        SymbolRegistry reg = new SymbolRegistry();
        ZorkaAsyncThread<SymbolicRecord> output = output(false, retries, reg, zico);
        STraceBufChunk chunk = chunk(reg);
        journal.clear();
        output.submit(chunk);
        return String.join(" ", journal);
    }

    /** The second half of the trace id comes first in the header: a mistake that the move keeps. */
    private Zico stracerZico() {
        return new Zico(STRACE_AGD, STRACE_TRC, "8448eb211c80319c0af7651916cd43dd");
    }

    @Test
    public void straceChunkIsSentUpToItsPosition() {
        assertEquals("A T", sendChunk(0, stracerZico()));
    }

    @Test
    public void straceChunkIsNotSentAfterItsSymbolsFailed() {
        assertEquals("A " + E401_AGD + " w1", sendChunk(0, stracerZico().agd(status(401))));
        assertEquals("A I w1 A T", sendChunk(1, stracerZico().agd(status(401))));
    }

    @Test
    public void straceChunkIsSentAgainWithANewSession() {
        assertEquals("A T I w1 A T", sendChunk(1, stracerZico().trc(status(401))));
    }
}
