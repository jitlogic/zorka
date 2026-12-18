package com.jitlogic.zico.testkit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-test HTTP server standing in for zico: records every request, answers with programmable statuses. */
final class TestAgentServer implements AutoCloseable {

    /** One recorded request. Header names as normalised by {@code com.sun.net.httpserver}. */
    record Request(String method, String protocol, String uri, Map<String, List<String>> headers, byte[] body) {

        Optional<String> header(String name) {
            return headers.entrySet().stream()
                    .filter(e -> e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty())
                    .map(e -> e.getValue().get(0))
                    .findFirst();
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new ArrayList<>();
    private final Deque<Integer> statuses = new ArrayDeque<>();
    private int defaultStatus = 202;

    TestAgentServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    URI baseUrl() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    /** Statuses for the next requests, in order; afterwards the default status applies. */
    synchronized TestAgentServer answer(int... next) {
        for (int s : next) {
            statuses.add(s);
        }
        return this;
    }

    /** Status of every request not covered by {@link #answer}; 202 unless set. */
    synchronized TestAgentServer answerAlways(int status) {
        defaultStatus = status;
        return this;
    }

    synchronized List<Request> requests() {
        return List.copyOf(requests);
    }

    private void handle(HttpExchange ex) throws IOException {
        byte[] body;
        try (InputStream in = ex.getRequestBody()) {
            body = in.readAllBytes();
        }
        int status;
        synchronized (this) {
            requests.add(new Request(ex.getRequestMethod(), ex.getProtocol(), ex.getRequestURI().toString(),
                    new LinkedHashMap<>(ex.getRequestHeaders()), body));
            Integer next = statuses.poll();
            status = next != null ? next : defaultStatus;
        }
        ex.sendResponseHeaders(status, -1);
        ex.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
