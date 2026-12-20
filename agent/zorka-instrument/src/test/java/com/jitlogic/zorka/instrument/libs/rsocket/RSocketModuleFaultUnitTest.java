package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Payloads and metadata that fail the {@code libs/rsocket} carriers (throwing {@code getMetadata}, malformed composite
 * metadata, released metadata, a non-composite encoder, resolved asynchronous metadata), requests that fail before
 * their frame goes out (a closed connection, a rejected payload, a failed send, metadata that fails to encode), an
 * encoder encoded twice (also after a failed or cancelled connection), a blocked fire-and-forget and a publisher
 * subscribed twice leave every interaction's frames, signals and
 * payload reference counts as they are without the agent (requests differ only by the tracing entry); nothing reaches the processor guard (AC 2). The
 * fault-injection kit ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile
 * objects.
 */
public class RSocketModuleFaultUnitTest extends RSocketTestBase {

    private static final Object[][] REQUESTS = {
        {"rr", "echo", "hello", null, "spring", "payload"},
        {"rr", "echo", "hello", null, "spring", "error"},
        {"stream", "echo", "2", null, "spring", "complete"},
        {"stream", "echo", "2", null, "connecting", "cancel"},
        {"fnf", "echo", "hello", null, "spring", "none"},
        {"fnf", "echo", "hello", null, "throwing", "none"},
        {"rr", "echo", "hello", null, "plain", "payload"},
        {"rr", "echo", "hello", null, "async", "payload"},
        {"rr", "echo", "hello", null, "noncomposite", "payload"},
        {"rr", "echo", "hello", null, "spring", "closed"},
        {"stream", "echo", "2", null, "spring", "closed"},
        {"fnf", "echo", "hello", null, "connecting", "closed"},
        {"rr", "echo", "hello", null, "spring", "rejected"},
        {"stream", "echo", "2", null, "plain", "rejected"},
        {"fnf", "echo", "hello", null, "spring", "rejected"},
        {"rr", "echo", "hello", null, "spring", "sendfail"},
        {"stream", "echo", "2", null, "spring", "sendfail"},
        {"fnf", "echo", "hello", null, "spring", "sendfail"},
        {"rr", "echo", "hello", Collections.singletonMap("text/plain", new IllegalArgumentException("no encoder")),
            "spring", "none"},
        {"fnf", "echo", "hello", null, "blocking", "none"},
        {"fnf", "echo", "hello", null, "blocking", "closed"},
    };

    /** Scenarios other than {@code request} and {@code respond}, with their arguments. */
    private static final Object[][] OTHERS = {
        {"retried", "echo", "hello"},
        {"retriedThroughClient", "echo", "hello", "refused"},
        {"retriedThroughClient", "echo", "hello", "cancel"},
        {"resubscribed", "echo", "hello", "after"},
        {"resubscribed", "echo", "hello", "during"},
    };

    private static final byte[] MALFORMED = {(byte) 0xFE, 0, 0, 9, 4, 'e'};

    private Object[][] responds() {
        byte[] md = zipkinMetadata("echo", T, S, P);
        return new Object[][]{
            {"rr", md, "hi", "none", false},
            {"rr", md, "fail", "none", false},
            {"rr", MALFORMED, "hi", "none", false},
            {"rr", null, "hi", "broken", false},
            {"rr", md, "hi", "released", false},
            {"fnf", md, "log", "released", false},
            {"stream", md, "ticks", "cancel", false},
            {"stream", MALFORMED, "2", "none", false},
            {"fnf", md, "log", "none", false},
            {"fnf", null, "log", "broken", true},
            {"fnf", MALFORMED, "fail", "none", false},
            {"rr", md, "hi", "fragmented", false},
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(TransformingLoader loader, String scenario, Object[] args) {
        return (Map<String, Object>) loader.call(RSocketFixture.APP, scenario, args);
    }

    @Test
    public void everyInteractionGivesWhatItGivesWithoutTheAgent() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        try (InstrumentFixture plain = InstrumentFixture.builder().tracer(false).start()) {
            for (Object[] a : REQUESTS) {
                TransformingLoader base = new TransformingLoader(plain.agent(), RSocketFixture.PREFIXES);
                TransformingLoader instrumented = new TransformingLoader(f.agent(), RSocketFixture.PREFIXES);
                Map<String, Object> expected = call(base, "request", a);
                Map<String, Object> actual = call(instrumented, "request", a);
                // the metadata differs by the context written into it
                expected.remove("metadata");
                actual.remove("metadata");
                assertEquals(Arrays.toString(a), expected, actual);
            }
            for (Object[] o : OTHERS) {
                Object[] a = Arrays.copyOfRange(o, 1, o.length);
                Map<String, Object> expected = call(new TransformingLoader(plain.agent(), RSocketFixture.PREFIXES),
                    (String) o[0], a);
                Map<String, Object> actual = call(new TransformingLoader(f.agent(), RSocketFixture.PREFIXES),
                    (String) o[0], a);
                expected.remove("metadata");
                actual.remove("metadata");
                assertEquals(Arrays.toString(o), expected, actual);
            }
            for (Object[] a : responds()) {
                TransformingLoader base = new TransformingLoader(plain.agent(), RSocketFixture.PREFIXES);
                TransformingLoader instrumented = new TransformingLoader(f.agent(), RSocketFixture.PREFIXES);
                assertEquals(Arrays.toString(a), String.valueOf(call(base, "respond", a)),
                    String.valueOf(call(instrumented, "respond", a)));
            }
        }
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void malformedMetadataStartsANewTraceWithoutRoute() {
        respond("rr", MALFORMED, "hi", "none", false);

        List<TraceRecord> spans = rpcSpans();
        assertEquals(describe(spans), 1, spans.size());
        assertNull(attr(spans.get(0), "rpc.method"));
        assertEquals(0L, ctx(spans.get(0)).getParentId());
        assertEquals(1L, zabbix("rpc.server.calls[]"));
    }
}
