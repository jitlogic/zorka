package com.jitlogic.zico.collector.ingest;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.collector.AgentDataHandler;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Internal to zico-collector (public only because {@code AgentSessions} lives in the parent package): one Agent
 * Session — its Symbols, its lock, when it was last used, its Span indexer and the last trace stored for it. Callers
 * hold {@link #lock()} around {@link #defineSymbols} and {@link #index}; {@link #isLastStored} and {@link #stored}
 * need no lock.
 */
public final class AgentSession {

    /** What identifies a stored trace; the Spans themselves are not kept (they carry the payload). */
    private record StoredTrace(String traceId, List<Long> spanIds) {

        static StoredTrace of(String traceId, List<Span> spans) {
            return new StoredTrace(traceId, spans.stream().map(Span::spanId).toList());
        }
    }

    private final SymbolRegistry registry = new SymbolRegistry();
    private final ReentrantLock lock = new ReentrantLock();
    private final SpanIndexer indexer = new SpanIndexer(registry);
    private final AtomicReference<StoredTrace> lastStored;
    private volatile long lastSeen;

    /**
     * @param replaced the live Session of the same id that a reset replaces, or null. Both share the memory of the
     *                 last stored trace (not a copy of it): a request still storing through the replaced Session
     *                 is then known to the new one.
     */
    public AgentSession(long nowMs, AgentSession replaced) {
        this.lastSeen = nowMs;
        this.lastStored = replaced != null ? replaced.lastStored : new AtomicReference<>();
    }

    public ReentrantLock lock() {
        return lock;
    }

    public long lastSeen() {
        return lastSeen;
    }

    public void touch(long nowMs) {
        lastSeen = nowMs;
    }

    /** Whether these are the trace id and Span ids, in order, of the last {@link #stored} trace. */
    public boolean isLastStored(String traceId, List<Span> spans) {
        return StoredTrace.of(traceId, spans).equals(lastStored.get());
    }

    /** Remembers a trace whose Spans are stored. */
    public void stored(String traceId, List<Span> spans) {
        lastStored.set(StoredTrace.of(traceId, spans));
    }

    /**
     * Adds the STRING_DEF/METHOD_DEF records of an agd body (ids already known are kept).
     *
     * @throws RuntimeException on malformed data or any trace record
     */
    public void defineSymbols(byte[] body) {
        new TraceDataReader(new CborDataReader(body), new AgentDataHandler(registry)).run();
    }

    /**
     * The Spans of a trc body, in the order their TRACE_END is read. All or nothing.
     *
     * @param traceId lowercase hex
     * @throws RuntimeException on malformed data; nothing is returned then
     */
    public List<Span> index(String traceId, byte[] body) {
        return indexer.index(traceId, body);
    }
}
