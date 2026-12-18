package com.jitlogic.zico.store.elastic.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Minimal Elasticsearch stand-in: records every request and answers with a configurable canned response. */
final class StubServer implements AutoCloseable {

    record Request(String method, String pathAndQuery, String contentType, String authorization, byte[] body) {
        String bodyString() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    record Response(int status, String body, long delayMillis) {}

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private volatile Response response = new Response(200, "{}", 0);

    StubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    private void handle(HttpExchange ex) throws IOException {
        var body = ex.getRequestBody().readAllBytes();
        var uri = ex.getRequestURI();
        requests.add(new Request(
                ex.getRequestMethod(),
                uri.getRawPath() + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : ""),
                ex.getRequestHeaders().getFirst("Content-Type"),
                ex.getRequestHeaders().getFirst("Authorization"),
                body));
        var r = response;
        if (r.delayMillis() > 0) {
            try {
                Thread.sleep(r.delayMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        var out = r.body().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(r.status(), out.length == 0 ? -1 : out.length);
        if (out.length > 0) {
            try (var os = ex.getResponseBody()) {
                os.write(out);
            }
        }
        ex.close();
    }

    StubServer respond(int status, String body) {
        response = new Response(status, body, 0);
        return this;
    }

    StubServer respondAfter(long delayMillis, int status, String body) {
        response = new Response(status, body, delayMillis);
        return this;
    }

    URI url() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    List<Request> requests() {
        return requests;
    }

    Request last() {
        return requests.get(requests.size() - 1);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
