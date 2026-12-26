package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.TraceFlags;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.HttpConstants;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;

/** Drives the agent's Local Tracer and its HTTP output into {@link #sessions}, on the caller's thread. */
abstract class LocalTracerSupport {

    static final long MS = 1_000_000L;

    /** Flags {@code Tracer.traceBegin} begins a Span with. */
    private static final int BEGIN_FLAGS = TraceFlags.THREAD_NAME_ATTR | TraceFlags.DROP_INTERIM;

    final RecordingStore store = new RecordingStore();
    private final AgentSessions sessions =
            new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());

    final SymbolRegistry symbols = new SymbolRegistry();
    final LTraceOutput output;
    LTraceHandler tracer;

    LocalTracerSupport() {
        this(Map.of("http.qlen", "0", "http.retries", "0"));
    }

    /** @param conf configuration of the agent's HTTP output; with {@code http.qlen} 0 it sends on the caller's thread */
    LocalTracerSupport(Map<String, String> conf) {
        output = new LTraceOutput(new ZorkaConfig(new Properties()), conf, symbols,
                new HttpTraceTransport(this::exchange));
        tracer = new LTraceHandler(output, symbols, null);
    }

    /** One request of the agent's HTTP output: straight into {@link #sessions}. A test may lose requests or replies. */
    HttpMessage exchange(HttpMessage request) {
        String session = request.getHeader(HttpConstants.HDR_ZORKA_SESSION_ID);
        IngestResult result = request.getUri().endsWith("/submit/agd")
                ? sessions.submitAgd(session, "true".equals(request.getHeader(HttpConstants.HDR_ZORKA_SESSION_RESET)), request.getBody())
                : sessions.submitTrc(session, request.getHeader(HttpConstants.HDR_ZORKA_TRACE_ID), request.getBody());
        assertThat(result.status()).isEqualTo(IngestResult.Status.ACCEPTED);
        return HttpMessage.RESP(202, "");
    }

    void enter(String method, long tstamp) {
        tracer.traceEnter(symbols.methodId(new SymbolicMethod(symbols.symbolId("com.example.Orders"),
                symbols.symbolId(method), symbols.symbolId("()V"))), tstamp);
    }

    /** Begins a Span on the Method Call on top. */
    void begin(long minimumTime) {
        tracer.traceBegin(symbols.symbolId("APP"), 1L, BEGIN_FLAGS);
        tracer.setMinimumTraceTime(minimumTime);
    }

    void enterSpan(String method, long tstamp, long minimumTime) {
        enter(method, tstamp);
        begin(minimumTime);
    }

    Span span(String method) {
        return store.spans().stream().filter(s -> s.method().equals(method)).findFirst().orElseThrow();
    }
}
