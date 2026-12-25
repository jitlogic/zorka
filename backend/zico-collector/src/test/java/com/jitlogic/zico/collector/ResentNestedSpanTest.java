package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.HttpConstants;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * As {@link UnsentNestedSpanTest}, over the agent's {@code HttpClient}, which sends a request again by itself when the
 * connection ends before the reply.
 */
@Timeout(30)
class ResentNestedSpanTest extends LocalTracerSupport {

    /** Instead of a reply status: zico stores the chunk, then the connection is cut. */
    private static final int STORE_AND_CUT = 0;

    /** What the next trc requests get; zico answers the rest. */
    private final Queue<Integer> replies = new ConcurrentLinkedQueue<>();
    /** The trc requests on the wire: what they got. */
    private final List<Integer> wire = Collections.synchronizedList(new ArrayList<>());

    private HttpServer server;
    private HttpClient client;

    ResentNestedSpanTest() {
        super(Map.of("http.qlen", "0", "http.retries", "1", "http.retry.time", "1"));
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::serve);
        server.start();
        client = clientFor(server.getAddress().getPort());
    }

    private static HttpClient clientFor(int port) {
        return new HttpClient(new HttpConfig(), "http://127.0.0.1:" + port, new MethodCallStatistics());
    }

    @AfterEach
    void stopServer() {
        client.close();
        server.stop(0);
    }

    @Override
    HttpMessage exchange(HttpMessage request) {
        return client.handle(request);
    }

    private void serve(HttpExchange http) throws IOException {
        HttpMessage request = HttpMessage.POST(http.getRequestURI().getPath(), http.getRequestBody().readAllBytes());
        for (String name : List.of(HttpConstants.HDR_ZORKA_SESSION_ID, HttpConstants.HDR_ZORKA_SESSION_RESET,
                HttpConstants.HDR_ZORKA_TRACE_ID)) {
            if (http.getRequestHeaders().getFirst(name) != null) {
                request.header(name, http.getRequestHeaders().getFirst(name));
            }
        }
        boolean trc = request.getUri().endsWith("/submit/trc");
        Integer reply = trc ? replies.poll() : null;
        if (reply == null || reply == STORE_AND_CUT) {
            int status = super.exchange(request).getStatus();
            reply = reply == null ? Integer.valueOf(status) : reply;
        }
        if (trc) {
            wire.add(reply);
        }
        if (reply != STORE_AND_CUT) {
            http.sendResponseHeaders(reply, -1);
        }
        http.close(); // without a reply it closes the connection
    }

    private List<String> storedAfterRootWithAAndB() {
        enterSpan("root", 10 * MS, 0);
        enterSpan("a", 11 * MS, 0);
        enterSpan("b", 12 * MS, 500 * MS);
        tracer.traceReturn(20 * MS);
        tracer.traceReturn(30 * MS);
        tracer.traceReturn(40 * MS);
        return store.spans().stream().map(Span::method).toList();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 412, 429, 500})
    void spanStoredBeforeTheConnectionWasCutIsNotStoredAgainWhenTheClientsResendIsRefused(int status) {
        replies.addAll(List.of(STORE_AND_CUT, status, status));

        assertThat(storedAfterRootWithAAndB()).containsExactly("b", "a", "root");
        assertThat(wire).containsExactly(STORE_AND_CUT, status, status, 202);
    }

    @Test
    void spanEveryRequestOfWhichWasRefusedIsStoredFromTheSpanAroundIt() {
        replies.addAll(List.of(500, 500));

        assertThat(storedAfterRootWithAAndB()).containsExactly("b", "a", "root");
        assertThat(wire).containsExactly(500, 500, 202);
    }

    @Test
    void spanIsStoredFromTheSpanAroundItWhenZicoCouldNotBeReachedMeanwhile() throws IOException {
        HttpClient reaching = client;
        enterSpan("root", 10 * MS, 0);
        enterSpan("a", 11 * MS, 0);
        // Bound, but not listening: connects are refused, and nobody else can get the port.
        try (Socket refusing = new Socket()) {
            refusing.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            client = clientFor(refusing.getLocalPort());
            tracer.traceReturn(30 * MS);
        } finally {
            client = reaching;
        }
        assertThat(wire).isEmpty();
        tracer.traceReturn(40 * MS);

        assertThat(store.spans()).extracting(Span::method).containsExactly("a", "root");
    }
}
