package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FakeAgentTest {

    private static final String SESSION = "00000000cafebabe";

    private TestAgentServer server;
    private FakeAgent agent;

    @BeforeEach
    void start() throws Exception {
        server = new TestAgentServer();
        agent = new FakeAgent(server.baseUrl(), new TraceBuilder(), SESSION);
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private static Call trace() {
        return Call.of("app.Web", "handle", "()V").at(0, 1000).begin("http", 1000L).attr("component", "http")
                .child(Call.of("app.Svc", "run", "()V").at(10, 100));
    }

    @Test
    void firstSendPostsAgdWithResetThenTrc() {
        FakeAgent.SendResult result = agent.send(trace());

        assertThat(result.delivered()).isTrue();
        assertThat(result.attempts()).isEqualTo(1);
        List<TestAgentServer.Request> requests = server.requests();
        assertThat(requests).extracting(TestAgentServer.Request::uri)
                .containsExactly(AgentProtocol.SUBMIT_AGD, AgentProtocol.SUBMIT_TRC);
        TestAgentServer.Request agd = requests.get(0);
        TestAgentServer.Request trc = requests.get(1);
        assertThat(agd.header("X-Zorka-Session-ID")).contains(SESSION);
        assertThat(agd.header("X-Zorka-Session-Reset")).contains("true");
        assertThat(agd.body()).isEqualTo(result.submission().agd());
        assertThat(trc.header("X-Zorka-Session-ID")).contains(SESSION);
        assertThat(trc.header("X-Zorka-Session-Reset")).contains("false");
        assertThat(trc.header("X-Zorka-Trace-ID")).hasValueSatisfying(id -> assertThat(id).matches("[0-9a-f]{32}"));
        assertThat(trc.body()).isEqualTo(result.submission().trc());
        assertEveryRequestHasContentHeaders();
    }

    @Test
    void secondSendOfKnownMethodsPostsTrcOnly() {
        agent.send(trace());

        FakeAgent.SendResult result = agent.send(trace());

        assertThat(result.delivered()).isTrue();
        assertThat(server.requests()).extracting(TestAgentServer.Request::uri)
                .containsExactly(AgentProtocol.SUBMIT_AGD, AgentProtocol.SUBMIT_TRC, AgentProtocol.SUBMIT_TRC);
        assertEveryRequestHasContentHeaders();
    }

    @Test
    void rejectedTrcMakesTheAgentResendAllSymbolsWithReset() {
        agent.send(trace());
        server.answer(401);

        FakeAgent.SendResult result = agent.send(trace());

        assertThat(result.delivered()).isTrue();
        assertThat(result.attempts()).isEqualTo(2);
        List<TestAgentServer.Request> requests = server.requests();
        assertThat(requests).extracting(TestAgentServer.Request::uri).containsExactly(
                AgentProtocol.SUBMIT_AGD, AgentProtocol.SUBMIT_TRC,
                AgentProtocol.SUBMIT_TRC,
                AgentProtocol.SUBMIT_AGD, AgentProtocol.SUBMIT_TRC);
        TestAgentServer.Request agd = requests.get(3);
        assertThat(agd.header("X-Zorka-Session-Reset")).contains("true");
        assertThat(TraceEvents.decode(agd.body())).containsExactly(
                "STRING app.Web", "STRING handle", "STRING ()V", "METHOD app.Web.handle()V",
                "STRING http", "STRING component",
                "STRING app.Svc", "STRING run", "METHOD app.Svc.run()V");
        assertThat(requests.get(4).header("X-Zorka-Session-Reset")).contains("false");
        assertThat(agent.exchanges()).extracting(FakeAgent.Exchange::status)
                .containsExactly(202, 202, 401, 202, 202);
        assertEveryRequestHasContentHeaders();
    }

    @Test
    void givesUpAfterRetriesPlusOneAttempts() {
        server.answerAlways(500);

        FakeAgent.SendResult result = agent.retries(2).send(trace());

        assertThat(result.delivered()).isFalse();
        assertThat(result.attempts()).isEqualTo(3);
        assertThat(server.requests()).hasSize(3).allSatisfy(r -> {
            assertThat(r.uri()).isEqualTo(AgentProtocol.SUBMIT_AGD);
            assertThat(r.header("X-Zorka-Session-Reset")).contains("true");
        });
        assertEveryRequestHasContentHeaders();
    }

    @Test
    void backoffDoublesBetweenAttempts() {
        server.answerAlways(500);
        long t0 = System.nanoTime();

        agent.retries(2).backoff(Duration.ofMillis(40)).send(trace());

        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isGreaterThanOrEqualTo(Duration.ofMillis(120));
    }

    @Test
    void connectionFailureIsRecordedAsMinusOne() {
        URI closed = server.baseUrl();
        server.close();
        FakeAgent offline = new FakeAgent(closed, new TraceBuilder(), SESSION).retries(1);

        FakeAgent.SendResult result = offline.send(trace());

        assertThat(result.delivered()).isFalse();
        assertThat(result.attempts()).isEqualTo(2);
        assertThat(offline.exchanges()).extracting(FakeAgent.Exchange::status).containsExactly(-1, -1);
        assertThat(offline.exchanges().get(0).headers()).containsKey(AgentProtocol.SESSION_RESET);
    }

    @Test
    void nullSessionIdIsRejectedAtConstruction() {
        assertThatThrownBy(() -> new FakeAgent(server.baseUrl(), new TraceBuilder(), null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("sessionId");
    }

    @Test
    void restartStartsANewSession() {
        FakeAgent fresh = new FakeAgent(server.baseUrl());
        fresh.send(trace());
        String before = fresh.sessionId();

        fresh.restart();
        fresh.send(trace());

        assertThat(before).matches("[0-9a-f]{16}");
        assertThat(fresh.sessionId()).matches("[0-9a-f]{16}").isNotEqualTo(before);
        TestAgentServer.Request agd = server.requests().get(2);
        assertThat(agd.uri()).isEqualTo(AgentProtocol.SUBMIT_AGD);
        assertThat(agd.header("X-Zorka-Session-ID")).contains(fresh.sessionId());
        assertThat(agd.header("X-Zorka-Session-Reset")).contains("true");
    }

    private void assertEveryRequestHasContentHeaders() {
        assertThat(server.requests()).isNotEmpty().allSatisfy(r -> {
            assertThat(r.header("Content-Type")).contains("application/zorka+cbor+v1");
            assertThat(r.header("Content-Length")).contains(Integer.toString(r.body().length));
        });
    }
}
