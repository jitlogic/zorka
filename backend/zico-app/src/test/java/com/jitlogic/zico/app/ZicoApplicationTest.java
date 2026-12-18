package com.jitlogic.zico.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.app.security.UiSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMetrics
class ZicoApplicationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @Value("${local.server.port}")
    int port;

    private HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void healthIsUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    void prometheusExposesJvmMetrics() throws Exception {
        HttpResponse<String> response = get("/actuator/prometheus");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("jvm_memory_used_bytes");
    }

    @Test
    void htmxIsServedFromTheWebjarWithoutVersionInThePath() throws Exception {
        HttpResponse<String> response = get("/webjars/htmx.org/dist/htmx.min.js");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isNotEmpty();
    }

    @Test
    void indexPageRendersThroughTheLayoutWithHtmxAndStylesheet() throws Exception {
        UiSession ui = UiSession.login("http://localhost:" + port, TestUsers.ALICE, TestUsers.ALICE_PASSWORD);
        HttpResponse<String> response = ui.get("/");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("text/html");
        assertThat(response.body())
                .contains("<!DOCTYPE html>")
                .contains("<html lang=\"en\">")
                .contains("<title>Traces · zico</title>")
                .contains("<link rel=\"stylesheet\" href=\"/css/zico.css\">")
                .contains("<script src=\"/webjars/htmx.org/dist/htmx.min.js\" defer>");
    }
}
