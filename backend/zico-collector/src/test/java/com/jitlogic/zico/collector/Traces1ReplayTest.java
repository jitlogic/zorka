package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Traces1ReplayTest {

    @Test
    void traces1GivesOneDbSpanWithItsMetadataAndBytes() {
        RecordingStore store = new RecordingStore();
        AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                Clock.systemUTC());
        List<RawDumpEntry> entries = Fixtures.traces1();

        List<IngestResult> results = RawDumpReplay.into(sessions, entries);

        assertThat(results).containsExactly(IngestResult.accepted(0), IngestResult.accepted(1));
        assertThat(store.spans()).hasSize(1);
        Span s = store.spans().get(0);
        assertThat(s.traceId()).isEqualTo("e510919ee436643e6ff5f80e5f8357a2");
        assertThat(Span.hex(s.spanId())).isEqualTo("daa83481d3fa575d");
        assertThat(s.parentId()).isZero();
        assertThat(s.traceType()).isEqualTo("db");
        assertThat(s.tstamp()).isEqualTo(1582092849693L);
        assertThat(s.durationNs()).isEqualTo(15004167L);
        assertThat(s.calls()).isEqualTo(1);
        assertThat(s.recs()).isEqualTo(1);
        assertThat(s.errors()).isZero();
        assertThat(s.error()).isFalse();
        assertThat(s.klass()).isEqualTo("org.h2.jdbc.JdbcPreparedStatement");
        assertThat(s.method()).isEqualTo("executeQuery");
        assertThat(s.exception()).isNull();
        // Wire order of the recorded trc (component first; local.service=audit is the fourth).
        assertThat(s.attrs()).containsExactly(
                Map.entry("component", "db"),
                Map.entry("thread.id", "1"),
                Map.entry("thread.name", "main"),
                Map.entry("local.service", "audit"),
                Map.entry("db.statement", "CALL SCHEMA()"),
                Map.entry("db.type", "sql"),
                Map.entry("db.url", "jdbc:h2:mem:audit"),
                Map.entry("local.host", "BROMBA"),
                Map.entry("local.pid", "4340"));

        CborPayload p = (CborPayload) s.payload();
        assertThat(ZorkaUtil.gunzip(p.traceData())).isEqualTo(entries.get(1).body());
        assertThat(ZorkaUtil.gunzip(p.symbolData())).isNotEmpty();
    }
}
