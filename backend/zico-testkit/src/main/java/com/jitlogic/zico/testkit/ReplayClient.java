package com.jitlogic.zico.testkit;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Sends Raw Dump entries to a zico instance as HTTP/1.1 POSTs with the recorded headers and body
 * ({@code Content-Length} set).
 */
public final class ReplayClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    private static final Set<String> RESTRICTED = Set.of("content-length", "host", "connection", "expect", "upgrade");

    private final URI baseUrl;
    private final Duration timeout;
    private final HttpClient client;

    public ReplayClient(URI baseUrl) {
        this(baseUrl, DEFAULT_TIMEOUT);
    }

    public ReplayClient(URI baseUrl, Duration timeout) {
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    /** POSTs {@code entry} to its uri resolved against the base URL; returns the HTTP status. */
    public int send(RawDumpEntry entry) throws IOException {
        HttpRequest.Builder req = HttpRequest.newBuilder(baseUrl.resolve(entry.uri()))
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofByteArray(entry.body()));
        for (Map.Entry<String, List<String>> h : entry.headers().entrySet()) {
            if (!RESTRICTED.contains(h.getKey().toLowerCase(Locale.ROOT))) {
                for (String v : h.getValue()) {
                    req.header(h.getKey(), v);
                }
            }
        }
        try {
            return client.send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            InterruptedIOException iie = new InterruptedIOException("interrupted sending " + entry.uri());
            iie.initCause(e);
            throw iie;
        }
    }

    /** Sends all entries in order; non-2xx replies do not stop the replay, an {@link IOException} does. */
    public List<ReplayResult> replay(List<RawDumpEntry> entries) throws IOException {
        List<ReplayResult> results = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            RawDumpEntry e = entries.get(i);
            results.add(new ReplayResult(i, e.uri(), send(e)));
        }
        return results;
    }
}
