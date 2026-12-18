package com.jitlogic.zico.app.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Agent requests at the HTTP level. Every reply is checked to carry a {@code Content-Length} equal to its body length
 * and no {@code Transfer-Encoding} (the agent mishandles chunked replies).
 */
final class AgentHttp {

    record Reply(int status, byte[] body, String contentType) {
        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final URI base;

    AgentHttp(int port) {
        this.base = URI.create("http://localhost:" + port);
    }

    URI base() {
        return base;
    }

    /** POST with {@code Content-Length}. */
    Reply post(String path, Map<String, String> headers, byte[] body) throws Exception {
        return send(path, headers, HttpRequest.BodyPublishers.ofByteArray(body));
    }

    /** POST without {@code Content-Length}: the body goes chunked. */
    Reply postChunked(String path, Map<String, String> headers, byte[] body) throws Exception {
        return send(path, headers, HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)));
    }

    private Reply send(String path, Map<String, String> headers, HttpRequest.BodyPublisher body) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(30)).POST(body);
        headers.forEach(req::header);
        HttpResponse<byte[]> rsp = client.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(rsp.headers().firstValue("Transfer-Encoding")).as("Transfer-Encoding of %s", path).isEmpty();
        assertThat(rsp.headers().firstValueAsLong("Content-Length")).as("Content-Length of %s", path)
                .hasValue(rsp.body().length);
        return new Reply(rsp.statusCode(), rsp.body(), rsp.headers().firstValue("Content-Type").orElse(null));
    }
}
