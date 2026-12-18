package com.jitlogic.zico.app.agent;

import com.jitlogic.zico.app.agent.AgentMetrics.Endpoint;
import com.jitlogic.zico.app.agent.AgentMetrics.Outcome;
import com.jitlogic.zico.app.agent.AgentMetrics.Reason;
import com.jitlogic.zico.app.store.ZicoCollectorProperties;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.testkit.AgentProtocol;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Agent endpoints {@code POST /agent/submit/agd} (Symbols) and {@code /agent/submit/trc} (trace data), wire-compatible
 * with agent 2.0.3. Each request runs these steps in order, on the request thread:
 *
 * <ol>
 * <li>Body limit ({@code zico.collector.max-body-size}): checked from {@code Content-Length}, else by reading at most
 * limit + 1 bytes. A larger body gets 202, {@code rejected{reason=too-large}}, and is neither read on nor dumped.</li>
 * <li>Raw Dump of the request, when enabled (also for requests that end in 401 or 500).</li>
 * <li>Session header: missing, blank or longer than 64 characters gets 401.</li>
 * <li>Trace ID ({@code trc} only): missing or not 16/32 hex digits gets 202, {@code rejected{reason=trace-id}}.</li>
 * <li>Ingestion through {@link AgentSessions}: ACCEPTED → 202, UNKNOWN_SESSION → 401, REJECTED → 202 with
 * {@code rejected{reason=payload}}, an exception → 500.</li>
 * </ol>
 *
 * <p>Replies: 202 with an empty body, 401 {@code {"reason":"invalid or missing session ID header"}}, 500
 * {@code {"reason":"internal error"}}. Every reply is a {@code byte[]} with an explicit {@code Content-Length}, never
 * chunked (the agent mishandles chunked replies); errors are answered here, never by Spring's error page. Malformed
 * data gets 202 rather than 4xx, because any non-2xx makes the agent resend the same payload (ADR "Malformed agent
 * payloads are accepted with 202"). Rejections are logged at WARN at most once a minute across both endpoints, 500s
 * at ERROR at most once a minute; the rest at DEBUG.
 */
@RestController
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    private static final byte[] UNAUTHORIZED = "{\"reason\":\"invalid or missing session ID header\"}"
            .getBytes(StandardCharsets.UTF_8);
    private static final byte[] INTERNAL_ERROR = "{\"reason\":\"internal error\"}".getBytes(StandardCharsets.UTF_8);

    private static final byte[] EMPTY = new byte[0];
    private static final Pattern TRACE_ID = Pattern.compile("[0-9a-fA-F]{16}|[0-9a-fA-F]{32}");
    private static final int MAX_SESSION_ID = 64;
    /** Session IDs logged as they are; anything else is logged as {@code <invalid>}. */
    private static final Pattern LOGGABLE_SESSION_ID = Pattern.compile("[0-9A-Za-z_-]{1,64}");
    /** Largest {@code byte[]} the JVM reliably allocates. */
    private static final long MAX_ARRAY = Integer.MAX_VALUE - 8;

    private final AgentSessions sessions;
    private final AgentMetrics metrics;
    private final RawDumpRecorder dump;
    private final int maxBodySize;
    /** Rejection WARNs of both endpoints share one budget. */
    private final LogRateLimiter rejectionLog;
    private final LogRateLimiter errorLog;

    AgentController(AgentSessions sessions, AgentMetrics metrics, RawDumpRecorder dump,
            ZicoCollectorProperties collector, Clock clock) {
        this.sessions = sessions;
        this.metrics = metrics;
        this.dump = dump;
        this.rejectionLog = new LogRateLimiter(clock);
        this.errorLog = new LogRateLimiter(clock);
        long max = collector.getMaxBodySize().toBytes();
        if (max <= 0 || max > MAX_ARRAY) {
            throw new IllegalArgumentException("zico.collector.max-body-size must be between 1B and " + MAX_ARRAY
                    + "B: " + collector.getMaxBodySize());
        }
        this.maxBodySize = (int) max;
    }

    @PostMapping(AgentProtocol.SUBMIT_AGD)
    ResponseEntity<byte[]> agd(HttpServletRequest request) {
        return handle(Endpoint.AGD, request);
    }

    @PostMapping(AgentProtocol.SUBMIT_TRC)
    ResponseEntity<byte[]> trc(HttpServletRequest request) {
        return handle(Endpoint.TRC, request);
    }

    private ResponseEntity<byte[]> handle(Endpoint endpoint, HttpServletRequest request) {
        Timer.Sample sample = metrics.start();
        Outcome outcome = Outcome.ERROR;
        try {
            outcome = process(endpoint, request);
        } catch (Exception e) {
            logError(endpoint, request, e);
        } finally {
            metrics.stop(sample, endpoint, outcome);
        }
        return switch (outcome) {
            case ACCEPTED, REJECTED -> accepted();
            case UNKNOWN_SESSION -> unauthorized();
            case ERROR -> internalError();
        };
    }

    /** Backstop for anything thrown outside {@link #handle}: still a 500 with {@code Content-Length}. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<byte[]> onException(Exception e, HttpServletRequest request) {
        logError(null, request, e);
        return internalError();
    }

    private Outcome process(Endpoint endpoint, HttpServletRequest request) throws IOException {
        byte[] body = readBody(request);
        if (body == null) {
            return rejected(Reason.TOO_LARGE, endpoint, request, "body larger than " + maxBodySize + " bytes");
        }
        dump.record(endpoint == Endpoint.AGD ? AgentProtocol.SUBMIT_AGD : AgentProtocol.SUBMIT_TRC, request, body);
        String sessionId = request.getHeader(AgentProtocol.SESSION_ID);
        if (sessionId == null || sessionId.isBlank() || sessionId.length() > MAX_SESSION_ID) {
            metrics.resync();
            return Outcome.UNKNOWN_SESSION;
        }
        boolean reset = false;
        IngestResult result;
        if (endpoint == Endpoint.AGD) {
            reset = "true".equalsIgnoreCase(request.getHeader(AgentProtocol.SESSION_RESET));
            result = sessions.submitAgd(sessionId, reset, body);
        } else {
            String traceId = request.getHeader(AgentProtocol.TRACE_ID);
            if (traceId == null || !TRACE_ID.matcher(traceId).matches()) {
                return rejected(Reason.TRACE_ID, endpoint, request,
                        traceId == null ? "missing trace ID header" : "invalid trace ID header");
            }
            result = sessions.submitTrc(sessionId, traceId, body);
        }
        switch (result.status()) {
            case ACCEPTED:
                if (reset) {
                    metrics.sessionStarted();
                }
                return Outcome.ACCEPTED;
            case UNKNOWN_SESSION:
                metrics.resync();
                return Outcome.UNKNOWN_SESSION;
            default:
                return rejected(Reason.PAYLOAD, endpoint, request, result.reason());
        }
    }

    /** Counts the rejection and logs it: WARN at most once a minute across both endpoints, DEBUG otherwise. */
    private Outcome rejected(Reason reason, Endpoint endpoint, HttpServletRequest request, String detail) {
        metrics.rejected(reason);
        long suppressed = rejectionLog.tryLog();
        String sessionId = loggable(request.getHeader(AgentProtocol.SESSION_ID));
        if (suppressed == LogRateLimiter.SUPPRESSED) {
            log.debug("agent request rejected: reason={}, endpoint={}, session={}: {}",
                    reason.tag, endpoint.tag, sessionId, detail);
        } else {
            log.warn("agent request rejected: reason={}, endpoint={}, session={}: {} ({} suppressed since the last "
                    + "one)", reason.tag, endpoint.tag, sessionId, detail, suppressed);
        }
        return Outcome.REJECTED;
    }

    private void logError(Endpoint endpoint, HttpServletRequest request, Exception e) {
        long suppressed = errorLog.tryLog();
        String where = endpoint != null ? endpoint.tag : request.getRequestURI();
        String sessionId = loggable(request.getHeader(AgentProtocol.SESSION_ID));
        if (suppressed == LogRateLimiter.SUPPRESSED) {
            log.debug("agent request failed: endpoint={}, session={}", where, sessionId, e);
        } else {
            log.error("agent request failed: endpoint={}, session={} ({} suppressed since the last one)",
                    where, sessionId, suppressed, e);
        }
    }

    private static String loggable(String sessionId) {
        return sessionId != null && LOGGABLE_SESSION_ID.matcher(sessionId).matches() ? sessionId : "<invalid>";
    }

    /** The body, or null when it is larger than {@code zico.collector.max-body-size} (then it is not read on). */
    private byte[] readBody(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > maxBodySize) {
            return null;
        }
        byte[] body = request.getInputStream().readNBytes(maxBodySize + 1);
        return body.length > maxBodySize ? null : body;
    }

    private static ResponseEntity<byte[]> accepted() {
        return ResponseEntity.status(HttpStatus.ACCEPTED).contentLength(0).body(EMPTY);
    }

    private static ResponseEntity<byte[]> unauthorized() {
        return json(HttpStatus.UNAUTHORIZED, UNAUTHORIZED);
    }

    private static ResponseEntity<byte[]> internalError() {
        return json(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR);
    }

    private static ResponseEntity<byte[]> json(HttpStatus status, byte[] body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).contentLength(body.length)
                .body(body);
    }
}
