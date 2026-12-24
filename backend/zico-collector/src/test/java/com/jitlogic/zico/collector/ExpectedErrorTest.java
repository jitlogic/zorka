package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.testkit.TraceFlags;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.HttpConstants;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.output.LTraceHttpOutput;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** A Span whose exception the agent marked expected, from chunks the agent's Local Tracer produced. */
class ExpectedErrorTest {

    private static final long MS = 1_000_000L;

    /** Flags {@code Tracer.traceBegin} begins a Span with. */
    private static final int BEGIN_FLAGS = TraceFlags.THREAD_NAME_ATTR | TraceFlags.DROP_INTERIM;

    private final RecordingStore store = new RecordingStore();
    private final AgentSessions sessions =
            new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());

    private final SymbolRegistry symbols = new SymbolRegistry();
    private final LTraceHandler tracer = new LTraceHandler(output(), symbols, null);
    private final Exception error = new IllegalStateException("out of stock");

    /** The agent's HTTP output, sending on the caller's thread straight into {@link #sessions}. */
    private LTraceHttpOutput output() {
        HttpHandler zico = request -> {
            String session = request.getHeader(HttpConstants.HDR_ZORKA_SESSION_ID);
            IngestResult result = request.getUri().endsWith("/submit/agd")
                    ? sessions.submitAgd(session, "true".equals(request.getHeader(HttpConstants.HDR_ZORKA_SESSION_RESET)), request.getBody())
                    : sessions.submitTrc(session, request.getHeader(HttpConstants.HDR_ZORKA_TRACE_ID), request.getBody());
            assertThat(result.status()).isEqualTo(IngestResult.Status.ACCEPTED);
            return HttpMessage.RESP(202, "");
        };
        return new LTraceHttpOutput(new ZorkaConfig(new Properties()),
                Map.of("http.qlen", "0", "http.retries", "0"), symbols, zico);
    }

    private void enter(String method, long tstamp) {
        tracer.traceEnter(symbols.methodId(new SymbolicMethod(symbols.symbolId("com.example.Orders"),
                symbols.symbolId(method), symbols.symbolId("()V"))), tstamp);
    }

    private void enterSpan(String method, long tstamp, long minimumTime) {
        enter(method, tstamp);
        tracer.traceBegin(symbols.symbolId("APP"), 1L, BEGIN_FLAGS);
        tracer.setMinimumTraceTime(minimumTime);
    }

    private Span span(String method) {
        return store.spans().stream().filter(s -> s.method().equals(method)).findFirst().orElseThrow();
    }

    @Test
    void sentSpanWithAnExpectedExceptionIsNotFailedAndShowsTheException() {
        enterSpan("reserve", 10 * MS, 0);
        tracer.markErrorExpected();
        tracer.traceError(error, 20 * MS);

        Span span = span("reserve");
        assertThat(span.error()).isFalse();
        assertThat(span.exception().message()).isEqualTo("out of stock");
        MethodCall root = CallTrees.of(span);
        assertThat(root.error()).isFalse();
        assertThat(root.exception().message()).isEqualTo("out of stock");
    }

    @Test
    void sentSpanWithoutTheCallIsFailed() {
        enterSpan("reserve", 10 * MS, 0);
        tracer.traceError(error, 20 * MS);

        assertThat(span("reserve").error()).isTrue();
        assertThat(CallTrees.of(span("reserve")).error()).isTrue();
    }

    @Test
    void shortNestedSpanWithAnExpectedExceptionIsNotFailedAndShowsTheException() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, 500 * MS);
        enter("lookup", 11 * MS);
        tracer.traceReturn(18 * MS);
        tracer.markErrorExpected();
        tracer.traceError(error, 19 * MS);
        tracer.traceReturn(20 * MS);

        assertThat(store.spans()).extracting(Span::method).containsExactlyInAnyOrder("placeOrder", "reserve");
        Span nested = span("reserve");
        assertThat(nested.error()).isFalse();
        assertThat(nested.exception().message()).isEqualTo("out of stock");
        assertThat(CallTrees.of(nested).children()).singleElement()
                .satisfies(call -> assertThat(call.error()).isFalse());

        assertThat(span("placeOrder").error()).isFalse();
        MethodCall inTree = CallTrees.of(span("placeOrder")).children().get(0);
        assertThat(inTree.error()).isFalse();
        assertThat(inTree.exception().message()).isEqualTo("out of stock");
    }

    @Test
    void enclosingSpanTheExceptionEscapesFromIsFailed() {
        enterSpan("placeOrder", 10 * MS, 0);
        enterSpan("reserve", 11 * MS, 500 * MS);
        tracer.markErrorExpected();
        tracer.traceError(error, 19 * MS);
        tracer.traceError(error, 20 * MS);

        assertThat(span("reserve").error()).isFalse();
        assertThat(span("placeOrder").error()).isTrue();
        assertThat(CallTrees.of(span("placeOrder")).error()).isTrue();
    }
}
