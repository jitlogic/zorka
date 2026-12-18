package com.jitlogic.zico.collector;

import com.jitlogic.zico.testkit.AgentProtocol;
import com.jitlogic.zico.testkit.RawDumpEntry;
import java.util.ArrayList;
import java.util.List;

/**
 * Feeds recorded agent requests into {@link AgentSessions}, as AGENT-API would. Part of the zico-collector test-jar;
 * its consumers also declare {@code zico-testkit} (test scope is not transitive through a test-jar).
 */
public final class RawDumpReplay {

    private RawDumpReplay() {
    }

    /**
     * One result per entry, in order. The uri must end with {@code /submit/agd} or {@code /submit/trc}; headers
     * are matched case-insensitively.
     *
     * @throws IllegalArgumentException for any other uri
     */
    public static List<IngestResult> into(AgentSessions s, List<RawDumpEntry> entries) {
        List<IngestResult> results = new ArrayList<>(entries.size());
        for (RawDumpEntry e : entries) {
            String sessionId = e.header(AgentProtocol.SESSION_ID).orElse(null);
            if (e.uri().endsWith("/submit/agd")) {
                boolean reset = Boolean.parseBoolean(e.header(AgentProtocol.SESSION_RESET).orElse("false").trim());
                results.add(s.submitAgd(sessionId, reset, e.body()));
            } else if (e.uri().endsWith("/submit/trc")) {
                results.add(s.submitTrc(sessionId, e.header(AgentProtocol.TRACE_ID).orElse(null), e.body()));
            } else {
                throw new IllegalArgumentException("not an agent submit uri: " + e.uri());
            }
        }
        return results;
    }
}
