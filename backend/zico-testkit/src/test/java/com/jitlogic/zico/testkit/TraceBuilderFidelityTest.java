package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The builder reproduces what agent 2.0.3 sent for the traces1.txt Span, compared as decoded events. */
class TraceBuilderFidelityTest {

    static Call fixtureCall() {
        return Call.of("org.h2.jdbc.JdbcPreparedStatement", "executeQuery", "()Ljava/sql/ResultSet;")
                .at(0, 15_004_167)
                .begin("db", 1582092849693L)
                .spanId(-2690843045142046883L)
                .attr("component", "db")
                .attr("thread.id", "1")
                .attr("thread.name", "main")
                .attr("local.service", "audit")
                .attr("db.statement", "CALL SCHEMA()")
                .attr("db.type", "sql")
                .attr("db.url", "jdbc:h2:mem:audit")
                .attr("local.host", "BROMBA")
                .attr("local.pid", "4340");
    }

    @Test
    void encodesTheFixtureSpanAsTheAgentDid() {
        List<RawDumpEntry> fixture = Fixtures.traces1();

        Submission s = new TraceBuilder().encode(fixtureCall());

        assertThat(TraceEvents.decode(s.agd(), s.trc()))
                .containsExactlyElementsOf(TraceEvents.decode(fixture.get(0).body(), fixture.get(1).body()));
        assertThat(s.spanIds()).containsExactly(-2690843045142046883L);
    }
}
