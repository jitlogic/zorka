package com.jitlogic.zico.app.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.testkit.AgentProtocol;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.FakeAgent;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.ReplayClient;
import com.jitlogic.zico.testkit.ReplayResult;
import com.jitlogic.zico.testkit.TraceBuilder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The agent endpoints on a real port, as agent 2.0.3 (and a misbehaving client) talks to them. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zico.collector.max-body-size=1KB", "zico.dump.enabled=true"})
@AutoConfigureMetrics
@Import(AgentApiTest.TestClock.class)
@ExtendWith(OutputCaptureExtension.class)
class AgentApiTest {

    static final String UNAUTHORIZED_BODY = "{\"reason\":\"invalid or missing session ID header\"}";

    static final Path DUMP;

    static {
        try {
            DUMP = Files.createTempDirectory("zico-agent-api").resolve("agent-dump.jsonl");
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void dumpPath(DynamicPropertyRegistry registry) {
        registry.add("zico.dump.path", DUMP::toString);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    TraceStore store;

    @Autowired
    MeterRegistry registry;

    @Autowired
    MutableClock clock;

    AgentHttp http;

    @BeforeEach
    void setUp() {
        http = new AgentHttp(port);
    }

    @Test
    void traces1ReplayIsAcceptedAndStoresItsOneSpan() throws Exception {
        long before = spansOf(Fixtures.TRACES1_TRACE_ID);

        List<ReplayResult> results = new ReplayClient(http.base()).replay(Fixtures.traces1());

        assertThat(results).extracting(ReplayResult::status).containsExactly(202, 202);
        assertThat(spansOf(Fixtures.TRACES1_TRACE_ID)).isEqualTo(before + 1);
    }

    @Test
    void traces1ReplayIsRecordedInTheRawDumpAsTheFixture() throws Exception {
        DumpTail dump = DumpTail.of(DUMP);

        new ReplayClient(http.base()).replay(Fixtures.traces1());

        assertThat(dump.appended()).containsExactlyElementsOf(Fixtures.traces1());
    }

    @Test
    void requestsEndingIn401AreRecordedToo() throws Exception {
        RawDumpEntry trc = Fixtures.traces1().get(1);
        Map<String, String> headers = firstValues(trc.headers());
        headers.remove(AgentProtocol.SESSION_ID);
        DumpTail dump = DumpTail.of(DUMP);

        assertThat(http.post(AgentProtocol.SUBMIT_TRC, headers, trc.body()).status()).isEqualTo(401);

        assertThat(dump.appended()).singleElement().satisfies(e -> {
            assertThat(e.uri()).isEqualTo(AgentProtocol.SUBMIT_TRC);
            assertThat(e.header(AgentProtocol.SESSION_ID)).isEmpty();
            assertThat(e.body()).isEqualTo(trc.body());
        });
    }

    @Test
    void traces1RepliesCarryAnEmptyBodyWithContentLength() throws Exception {
        for (RawDumpEntry e : Fixtures.traces1()) {
            AgentHttp.Reply reply = http.post(e.uri(), firstValues(e.headers()), e.body());

            assertThat(reply.status()).isEqualTo(202);
            assertThat(reply.body()).isEmpty();
        }
    }

    @Test
    void missingSessionHeaderGets401WithAJsonReason() throws Exception {
        RawDumpEntry trc = Fixtures.traces1().get(1);
        Map<String, String> headers = firstValues(trc.headers());
        headers.remove(AgentProtocol.SESSION_ID);

        AgentHttp.Reply reply = http.post(AgentProtocol.SUBMIT_TRC, headers, trc.body());

        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.contentType()).startsWith("application/json");
        assertThat(reply.text()).isEqualTo(UNAUTHORIZED_BODY);
    }

    @Test
    void sessionHeaderLongerThan64CharactersGets401() throws Exception {
        RawDumpEntry agd = Fixtures.traces1().get(0);
        Map<String, String> headers = firstValues(agd.headers());
        headers.put(AgentProtocol.SESSION_ID, "a".repeat(65));

        assertThat(http.post(AgentProtocol.SUBMIT_AGD, headers, agd.body()).status()).isEqualTo(401);
    }

    @Test
    void lowercaseHeaderNamesAreHonoured() throws Exception {
        List<RawDumpEntry> traces1 = Fixtures.traces1();
        String sid = newSessionId();
        long before = spansOf(Fixtures.TRACES1_TRACE_ID);

        AgentHttp.Reply agd = http.post(AgentProtocol.SUBMIT_AGD, Map.of(
                "content-type", AgentProtocol.CONTENT_TYPE,
                "x-zorka-session-id", sid,
                "x-zorka-session-reset", "TRUE"), traces1.get(0).body());
        AgentHttp.Reply trc = http.post(AgentProtocol.SUBMIT_TRC, Map.of(
                "content-type", AgentProtocol.CONTENT_TYPE,
                "x-zorka-session-id", sid,
                "x-zorka-trace-id", Fixtures.TRACES1_TRACE_ID), traces1.get(1).body());

        assertThat(agd.status()).isEqualTo(202);
        assertThat(trc.status()).isEqualTo(202);
        assertThat(spansOf(Fixtures.TRACES1_TRACE_ID)).isEqualTo(before + 1);
    }

    @Test
    void trcWithoutOrWithAnInvalidTraceIdGets202() throws Exception {
        String sid = knownSession();
        byte[] body = Fixtures.traces1().get(1).body();
        double rejected = rejected("trace-id");

        AgentHttp.Reply missing = http.post(AgentProtocol.SUBMIT_TRC, Map.of(AgentProtocol.SESSION_ID, sid), body);
        AgentHttp.Reply invalid = http.post(AgentProtocol.SUBMIT_TRC,
                Map.of(AgentProtocol.SESSION_ID, sid, AgentProtocol.TRACE_ID, "xyz"), body);

        assertThat(missing.status()).isEqualTo(202);
        assertThat(invalid.status()).isEqualTo(202);
        assertThat(rejected("trace-id")).isEqualTo(rejected + 2);
    }

    @Test
    void randomBytesUnderAKnownSessionAreAcceptedButRejectedAsPayload() throws Exception {
        String sid = knownSession();
        double rejected = rejected("payload");
        long spans = store.status().spanCount();
        DumpTail dump = DumpTail.of(DUMP);

        AgentHttp.Reply reply = http.post(AgentProtocol.SUBMIT_TRC,
                Map.of(AgentProtocol.SESSION_ID, sid, AgentProtocol.TRACE_ID, newTraceId()), randomPayload());

        assertThat(reply.status()).isEqualTo(202);
        assertThat(rejected("payload")).isEqualTo(rejected + 1);
        assertThat(store.status().spanCount()).isEqualTo(spans);
        assertThat(dump.appended()).singleElement().extracting(RawDumpEntry::body).isEqualTo(randomPayload());
    }

    @Test
    void bodyOverTheLimitWithContentLengthIsAcceptedUnreadAndNotDumped() throws Exception {
        assertTooLarge(false);
    }

    @Test
    void chunkedBodyOverTheLimitIsAcceptedAndNotDumped() throws Exception {
        assertTooLarge(true);
    }

    @Test
    void bodyOfExactlyTheLimitPasses() throws Exception {
        String sid = knownSession();
        double tooLarge = rejected("too-large");
        double payload = rejected("payload");
        DumpTail dump = DumpTail.of(DUMP);

        AgentHttp.Reply reply = http.post(AgentProtocol.SUBMIT_TRC,
                Map.of(AgentProtocol.SESSION_ID, sid, AgentProtocol.TRACE_ID, newTraceId()), new byte[1024]);

        assertThat(reply.status()).isEqualTo(202);
        assertThat(rejected("too-large")).isEqualTo(tooLarge);
        assertThat(rejected("payload")).isEqualTo(payload + 1);
        assertThat(dump.appended()).hasSize(1);
    }

    private void assertTooLarge(boolean chunked) throws Exception {
        String sid = knownSession();
        Map<String, String> headers = Map.of(AgentProtocol.SESSION_ID, sid, AgentProtocol.TRACE_ID, newTraceId());
        byte[] body = new byte[2048];
        double tooLarge = rejected("too-large");
        DumpTail dump = DumpTail.of(DUMP);

        AgentHttp.Reply reply = chunked
                ? http.postChunked(AgentProtocol.SUBMIT_TRC, headers, body)
                : http.post(AgentProtocol.SUBMIT_TRC, headers, body);

        assertThat(reply.status()).isEqualTo(202);
        assertThat(rejected("too-large")).isEqualTo(tooLarge + 1);
        assertThat(dump.appended()).isEmpty();
    }

    @Test
    void rejectionsLogOneWarnPerMinuteAndReportTheSuppressedOnes(CapturedOutput output) throws Exception {
        String sid = knownSession();
        Map<String, String> headers = Map.of(AgentProtocol.SESSION_ID, sid, AgentProtocol.TRACE_ID, newTraceId());
        clock.advance(Duration.ofSeconds(61)); // a fresh window, whatever earlier tests rejected

        int from = output.getOut().length();
        for (int i = 0; i < 5; i++) {
            assertThat(http.post(AgentProtocol.SUBMIT_TRC, headers, randomPayload()).status()).isEqualTo(202);
        }
        List<String> first = rejectionWarns(output, from);

        clock.advance(Duration.ofSeconds(61));
        from = output.getOut().length();
        http.post(AgentProtocol.SUBMIT_TRC, headers, randomPayload());
        List<String> second = rejectionWarns(output, from);

        assertThat(first).singleElement().asString().contains("payload").contains("trc").contains(sid);
        assertThat(second).singleElement().asString().contains("4 suppressed");
    }

    private static List<String> rejectionWarns(CapturedOutput output, int from) {
        return output.getOut().substring(from).lines()
                .filter(l -> l.contains("WARN") && l.contains("agent request rejected")).toList();
    }

    @Test
    void prometheusListsTheAgentMeters() throws Exception {
        HttpResponse<String> rsp = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(rsp.statusCode()).isEqualTo(200);
        assertThat(rsp.body())
                .contains("zico_agent_seconds_count{endpoint=\"agd\",outcome=\"accepted\"}")
                .contains("zico_agent_sessions_total")
                .contains("zico_agent_sessions_active")
                .contains("zico_agent_resyncs_total")
                .contains("zico_agent_rejected_total");
    }

    @Test
    void fakeAgentUnderAnUnknownSessionResendsItsSymbolsAfter401() throws Exception {
        String traceId = newTraceId();
        TraceBuilder builder = new TraceBuilder(ThreadLocalRandom.current().nextLong());
        builder.encode(trace(newTraceId())); // its Symbols now count as sent, but zico never saw them
        FakeAgent agent = new FakeAgent(http.base(), builder, newSessionId());
        double resyncs = count("zico.agent.resyncs");
        double started = count("zico.agent.sessions");

        FakeAgent.SendResult result = agent.send(trace(traceId));

        assertThat(result.delivered()).isTrue();
        assertThat(agent.exchanges()).extracting(FakeAgent.Exchange::status).containsExactly(401, 202, 202);
        assertThat(spansOf(traceId)).isEqualTo(1);
        assertThat(count("zico.agent.resyncs")).isEqualTo(resyncs + 1);
        assertThat(count("zico.agent.sessions")).isEqualTo(started + 1);
        assertThat(registry.get("zico.agent.sessions.active").gauge().value()).isGreaterThanOrEqualTo(1);
    }

    // --- helpers ---

    /** 64 bytes that are no valid trc payload (fixed seed: the payload counter proves they were rejected). */
    static byte[] randomPayload() {
        byte[] b = new byte[64];
        new Random(42).nextBytes(b);
        return b;
    }

    double count(String counter) {
        return registry.get(counter).counter().count();
    }

    double rejected(String reason) {
        Counter c = registry.get("zico.agent.rejected").tag("reason", reason).counter();
        return c.count();
    }

    static Call trace(String traceId) {
        return Call.of("app.Web", "handle", "()V").at(0, 1_000_000).begin("http", 1_700_000_000_000L)
                .traceId(traceId).attr("component", "http")
                .child(Call.of("app.Svc", "run", "()V").at(10, 100));
    }

    /** A Session zico knows: traces1's agd under a fresh Session ID. */
    String knownSession() throws Exception {
        String sid = newSessionId();
        RawDumpEntry agd = Fixtures.traces1().get(0);
        Map<String, String> headers = firstValues(agd.headers());
        headers.put(AgentProtocol.SESSION_ID, sid);
        assertThat(http.post(AgentProtocol.SUBMIT_AGD, headers, agd.body()).status()).isEqualTo(202);
        return sid;
    }

    long spansOf(String traceId) {
        return store.spanCounts(Set.of(traceId)).getOrDefault(traceId.toLowerCase(), 0);
    }

    static String newSessionId() {
        return String.format("%016x", ThreadLocalRandom.current().nextLong());
    }

    static String newTraceId() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return String.format("%016x%016x", r.nextLong(), r.nextLong());
    }

    static Map<String, String> firstValues(Map<String, List<String>> headers) {
        Map<String, String> m = new LinkedHashMap<>();
        headers.forEach((k, v) -> m.put(k, v.get(0)));
        return m;
    }
}
