package com.jitlogic.zico.collector;

import com.jitlogic.zico.collector.ingest.AgentSession;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Agent Sessions of all connected agents: turns {@code agd}/{@code trc} bodies into Spans and hands them to the
 * {@link TraceStore}. Thread-safe; one Session's requests run under its lock, {@link TraceStore#addAll} runs after
 * the lock is released. No own threads: expired Sessions are swept by {@code submit*} at most once a minute and
 * by {@link #expire()}.
 */
public final class AgentSessions {

    static final long SWEEP_INTERVAL_MS = 60_000;

    private static final Pattern SESSION_ID = Pattern.compile("[0-9a-fA-F]{1,32}");
    private static final Pattern TRACE_ID = Pattern.compile("[0-9a-fA-F]{16}|[0-9a-fA-F]{32}");

    private final TraceStore store;
    private final Clock clock;
    private final long timeoutMs;
    private final Map<String, AgentSession> sessions = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep;

    public AgentSessions(TraceStore store, AgentSessionsConfig cfg, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.timeoutMs = cfg.sessionTimeout().toMillis();
        this.lastSweep = new AtomicLong(clock.millis());
    }

    /**
     * Symbols and method defs. With {@code reset} a new Session replaces any existing one with that id; without,
     * the Session must exist. A rejected body removes the Session (its Symbols are incomplete), so the agent's
     * next request gets {@code UNKNOWN_SESSION} and it resends them.
     */
    public IngestResult submitAgd(String sessionId, boolean reset, byte[] body) {
        String key = sessionKey(sessionId);
        if (key == null) {
            return IngestResult.unknownSession();
        }
        long now = clock.millis();
        sweepIfDue(now);
        AgentSession s;
        if (reset) {
            s = new AgentSession(now);
        } else {
            s = live(key, now);
            if (s == null) {
                return IngestResult.unknownSession();
            }
            s.touch(now);
        }
        s.lock().lock();
        try {
            s.defineSymbols(body);
        } catch (RuntimeException e) {
            if (reset) {
                sessions.remove(key);
            } else {
                sessions.remove(key, s);
            }
            return IngestResult.rejected(reason(e));
        } finally {
            s.lock().unlock();
        }
        if (reset) {
            sessions.put(key, s);
        }
        return IngestResult.accepted(0);
    }

    /**
     * Trace data of one trace; all its Spans are stored or none.
     *
     * @param traceId 16 or 32 hex digits ({@code X-Zorka-Trace-ID})
     * @throws RuntimeException whatever {@link TraceStore#addAll} throws
     */
    public IngestResult submitTrc(String sessionId, String traceId, byte[] body) {
        String key = sessionKey(sessionId);
        if (key == null) {
            return IngestResult.unknownSession();
        }
        long now = clock.millis();
        sweepIfDue(now);
        AgentSession s = live(key, now);
        if (s == null) {
            return IngestResult.unknownSession();
        }
        s.touch(now);
        if (traceId == null || !TRACE_ID.matcher(traceId).matches()) {
            return IngestResult.rejected("invalid trace id");
        }
        List<Span> spans;
        s.lock().lock();
        try {
            spans = s.index(traceId.toLowerCase(Locale.ROOT), body);
        } catch (RuntimeException e) {
            return IngestResult.rejected(reason(e));
        } finally {
            s.lock().unlock();
        }
        store.addAll(spans);
        return IngestResult.accepted(spans.size());
    }

    public int sessionCount() {
        return sessions.size();
    }

    /** Removes expired Sessions; returns how many. */
    public int expire() {
        long now = clock.millis();
        lastSweep.set(now);
        int n = 0;
        for (Map.Entry<String, AgentSession> e : sessions.entrySet()) {
            if (expired(e.getValue(), now) && sessions.remove(e.getKey(), e.getValue())) {
                n++;
            }
        }
        return n;
    }

    private void sweepIfDue(long now) {
        long last = lastSweep.get();
        if (now - last >= SWEEP_INTERVAL_MS && lastSweep.compareAndSet(last, now)) {
            expire();
        }
    }

    /** The Session, or null when unknown or expired (an expired one is removed). */
    private AgentSession live(String key, long now) {
        AgentSession s = sessions.get(key);
        if (s != null && expired(s, now)) {
            sessions.remove(key, s);
            return null;
        }
        return s;
    }

    private boolean expired(AgentSession s, long now) {
        return now - s.lastSeen() > timeoutMs;
    }

    private static String sessionKey(String sessionId) {
        return sessionId != null && SESSION_ID.matcher(sessionId).matches()
                ? sessionId.toLowerCase(Locale.ROOT)
                : null;
    }

    private static String reason(RuntimeException e) {
        String msg = e.getMessage();
        return msg == null || msg.isBlank() ? e.getClass().getSimpleName() : e.getClass().getSimpleName() + ": " + msg;
    }
}
