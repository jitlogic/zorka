package com.jitlogic.zico.collector.ingest;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.collector.AgentDataHandler;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Internal to zico-collector (public only because {@code AgentSessions} lives in the parent package): one Agent
 * Session — its Symbols, its lock, when it was last used and its Span indexer. Callers hold {@link #lock()} around
 * {@link #defineSymbols} and {@link #index}.
 */
public final class AgentSession {

    private final SymbolRegistry registry = new SymbolRegistry();
    private final ReentrantLock lock = new ReentrantLock();
    private final SpanIndexer indexer = new SpanIndexer(registry);
    private volatile long lastSeen;

    public AgentSession(long nowMs) {
        this.lastSeen = nowMs;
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
