package com.jitlogic.zico.testkit;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Sends traces to zico the way agent 2.0.3 does ({@code LTraceHttpOutput.process}): one agd POST when there are new
 * Symbols (Session-Reset {@code true} on a fresh session or after a reset), then one trc POST. Any status >= 300 or
 * I/O error resets the session state and the trace is encoded and sent again, up to {@code retries + 1} attempts.
 * Not thread-safe.
 */
public final class FakeAgent {

    /** One request as sent, with the status received ({@code -1} on {@link IOException}). */
    public record Exchange(String uri, Map<String, List<String>> headers, int status) {
        public Exchange {
            headers = Map.copyOf(headers);
        }
    }

    /** Outcome of {@link #send}: whether the trace was delivered, after how many attempts, and the last encoding. */
    public record SendResult(boolean delivered, int attempts, Submission submission) {
    }

    private final TraceBuilder builder;
    private final ReplayClient client;
    private final Random random = new Random();
    private final List<Exchange> exchanges = new ArrayList<>();
    private String sessionId;
    private boolean clean = true;
    private int retries = 10;
    private Duration backoff = Duration.ZERO;

    /** A fresh agent with a new {@link TraceBuilder} and a random session id. */
    public FakeAgent(URI baseUrl) {
        this.client = new ReplayClient(baseUrl);
        this.builder = new TraceBuilder();
        this.sessionId = newSessionId();
    }

    public FakeAgent(URI baseUrl, TraceBuilder builder, String sessionId) {
        this.client = new ReplayClient(baseUrl);
        this.builder = Objects.requireNonNull(builder, "builder");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
    }

    /** Resends after a failure; default 10, as the agent. */
    public FakeAgent retries(int retries) {
        this.retries = retries;
        return this;
    }

    /** Wait before the n-th resend: {@code backoff × 2^(n−1)}; default 0, the agent uses 125 ms. */
    public FakeAgent backoff(Duration backoff) {
        this.backoff = Objects.requireNonNull(backoff, "backoff");
        return this;
    }

    public SendResult send(Call root) {
        Submission submission = null;
        int attempts = retries + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            submission = builder.encode(root);
            if (post(submission)) {
                return new SendResult(true, attempt, submission);
            }
            builder.reset();
            clean = true;
            if (attempt < attempts && !sleep(backoff.multipliedBy(1L << Math.min(attempt - 1, 30)))) {
                return new SendResult(false, attempt, submission);
            }
        }
        return new SendResult(false, attempts, submission);
    }

    /** Agent restart: new session id, all Symbols and methods are sent again. */
    public void restart() {
        sessionId = newSessionId();
        builder.reset();
        clean = true;
    }

    public String sessionId() {
        return sessionId;
    }

    /** Every request sent so far, in order. */
    public List<Exchange> exchanges() {
        return List.copyOf(exchanges);
    }

    /** Sends the agd (if any) and trc entries; false on the first failed request. */
    private boolean post(Submission submission) {
        for (RawDumpEntry entry : submission.entries(sessionId, clean)) {
            int status;
            try {
                status = client.send(entry);
            } catch (IOException e) {
                status = -1;
            }
            exchanges.add(new Exchange(entry.uri(), entry.headers(), status));
            if (status < 0 || status >= 300) {
                return false;
            }
            if (entry.uri().equals(AgentProtocol.SUBMIT_AGD)) {
                clean = false;
            }
        }
        return true;
    }

    private static boolean sleep(Duration d) {
        if (d.isZero()) {
            return true;
        }
        try {
            Thread.sleep(d);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private String newSessionId() {
        return String.format("%016x", random.nextLong());
    }
}
