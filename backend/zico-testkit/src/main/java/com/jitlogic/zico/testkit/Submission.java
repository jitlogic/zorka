package com.jitlogic.zico.testkit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the agent sends for one trace: the agd payload (new Symbols and methods; empty when none) and the trc
 * payload, the trace id and the Span ids in pre-order. Equality compares the payloads by content; the accessors
 * return copies.
 */
public record Submission(byte[] agd, byte[] trc, String traceId, List<Long> spanIds) {

    public Submission {
        agd = agd.clone();
        trc = trc.clone();
        spanIds = List.copyOf(spanIds);
    }

    @Override
    public byte[] agd() {
        return agd.clone();
    }

    @Override
    public byte[] trc() {
        return trc.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Submission other
                && Arrays.equals(agd, other.agd)
                && Arrays.equals(trc, other.trc)
                && Objects.equals(traceId, other.traceId)
                && spanIds.equals(other.spanIds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(agd), Arrays.hashCode(trc), traceId, spanIds);
    }

    @Override
    public String toString() {
        return "Submission[agd=" + agd.length + " bytes, trc=" + trc.length + " bytes, traceId=" + traceId
                + ", spanIds=" + spanIds + "]";
    }

    /**
     * The requests of this submission as Raw Dump entries, with the headers agent 2.0.3 sends: the agd entry
     * (omitted when {@link #agd} is empty) with Session-Reset {@code reset}, then the trc entry with Session-Reset
     * {@code false} and the trace id.
     */
    public List<RawDumpEntry> entries(String sessionId, boolean reset) {
        List<RawDumpEntry> entries = new ArrayList<>(2);
        if (agd.length > 0) {
            entries.add(new RawDumpEntry(AgentProtocol.SUBMIT_AGD, headers(sessionId, reset, null), agd));
        }
        entries.add(new RawDumpEntry(AgentProtocol.SUBMIT_TRC, headers(sessionId, false, traceId), trc));
        return entries;
    }

    private static Map<String, List<String>> headers(String sessionId, boolean reset, String traceId) {
        Map<String, List<String>> h = new LinkedHashMap<>();
        h.put("Content-Type", List.of(AgentProtocol.CONTENT_TYPE));
        h.put(AgentProtocol.SESSION_ID, List.of(sessionId));
        h.put(AgentProtocol.SESSION_RESET, List.of(Boolean.toString(reset)));
        if (traceId != null) {
            h.put(AgentProtocol.TRACE_ID, List.of(traceId));
        }
        return h;
    }
}
