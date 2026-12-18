package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReplayClientTest {

    private TestAgentServer server;

    @BeforeEach
    void start() throws Exception {
        server = new TestAgentServer();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void replaysTheFixtureAsHttp11Posts() throws Exception {
        List<RawDumpEntry> fixture = Fixtures.traces1();
        server.answer(202, 401);

        List<ReplayResult> results = new ReplayClient(server.baseUrl()).replay(fixture);

        assertThat(results).containsExactly(
                new ReplayResult(0, "/agent/submit/agd", 202),
                new ReplayResult(1, "/agent/submit/trc", 401));
        List<TestAgentServer.Request> requests = server.requests();
        assertThat(requests).hasSize(2);
        for (int i = 0; i < 2; i++) {
            TestAgentServer.Request r = requests.get(i);
            RawDumpEntry e = fixture.get(i);
            assertThat(r.method()).isEqualTo("POST");
            assertThat(r.protocol()).isEqualTo("HTTP/1.1");
            assertThat(r.uri()).isEqualTo(e.uri());
            assertThat(r.body()).isEqualTo(e.body());
            assertThat(r.header("Content-Length")).contains(Integer.toString(e.body().length));
            for (Map.Entry<String, List<String>> h : e.headers().entrySet()) {
                assertThat(r.header(h.getKey())).as(h.getKey()).contains(h.getValue().get(0));
            }
        }
    }

    @Test
    void restrictedHeadersAreDroppedAndTheRestSent() throws Exception {
        RawDumpEntry entry = new RawDumpEntry("/agent/submit/agd", Map.of(
                "content-length", List.of("999"),
                "Host", List.of("elsewhere"),
                "Connection", List.of("close"),
                "Expect", List.of("100-continue"),
                "X-Zorka-Session-ID", List.of("0123456789abcdef")), new byte[] {1, 2, 3});

        int status = new ReplayClient(server.baseUrl()).send(entry);

        assertThat(status).isEqualTo(202);
        TestAgentServer.Request r = server.requests().get(0);
        assertThat(r.header("Content-Length")).contains("3");
        assertThat(r.header("X-Zorka-Session-ID")).contains("0123456789abcdef");
        assertThat(r.header("Expect")).isEmpty();
    }
}
