package com.jitlogic.zico.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FixturesTest {

    @Test
    void traces1HoldsOneAgdAndOneTrcEntry() {
        List<RawDumpEntry> entries = Fixtures.traces1();

        assertThat(entries).extracting(RawDumpEntry::uri)
                .containsExactly("/agent/submit/agd", "/agent/submit/trc");
        assertThat(entries).extracting(e -> e.body().length).containsExactly(242, 156);

        RawDumpEntry agd = entries.get(0);
        assertThat(agd.headers().keySet())
                .containsExactly("content-type", "X-Zorka-Session-ID", "X-Zorka-Session-Reset");
        assertThat(agd.header("content-type")).contains("application/zorka+cbor+v1");
        assertThat(agd.header("X-Zorka-Session-ID")).contains("28db0db67003c823");
        assertThat(agd.header("X-Zorka-Session-Reset")).contains("true");

        RawDumpEntry trc = entries.get(1);
        assertThat(trc.headers().keySet())
                .containsExactly("content-type", "X-Zorka-Session-ID", "X-Zorka-Trace-ID");
        assertThat(trc.header("content-type")).contains("application/zorka+cbor+v1");
        assertThat(trc.header("X-Zorka-Session-ID")).contains("28db0db67003c823");
        assertThat(trc.header("X-Zorka-Trace-ID")).contains(Fixtures.TRACES1_TRACE_ID);
        assertThat(Fixtures.TRACES1_TRACE_ID).isEqualTo("e510919ee436643e6ff5f80e5f8357a2");
    }

    @Test
    void traces1DecodesToOneDbSpan() {
        List<RawDumpEntry> entries = Fixtures.traces1();

        List<String> agd = TraceEvents.decode(entries.get(0).body());
        assertThat(agd).filteredOn(e -> e.startsWith("STRING ")).hasSize(13);
        assertThat(agd).filteredOn(e -> e.startsWith("METHOD ")).hasSize(1);
        assertThat(agd).containsExactly(
                "STRING org.h2.jdbc.JdbcPreparedStatement",
                "STRING executeQuery",
                "STRING ()Ljava/sql/ResultSet;",
                "METHOD " + EXECUTE_QUERY,
                "STRING db",
                "STRING component",
                "STRING thread.id",
                "STRING thread.name",
                "STRING local.service",
                "STRING db.statement",
                "STRING db.type",
                "STRING db.url",
                "STRING local.host",
                "STRING local.pid");

        List<String> all = TraceEvents.decode(entries.get(0).body(), entries.get(1).body());
        assertThat(all.subList(agd.size(), all.size())).containsExactly(FIXTURE_TRC_EVENTS);
    }

    static final String EXECUTE_QUERY = "org.h2.jdbc.JdbcPreparedStatement.executeQuery()Ljava/sql/ResultSet;";

    /** The trc events of traces1.txt as spec.md § Fixture lists them. */
    static final String[] FIXTURE_TRC_EVENTS = {
        "START " + EXECUTE_QUERY + " +0",
        "BEGIN 1582092849693 db span=-2690843045142046883 parent=0",
        "ATTR component=db",
        "ATTR thread.id=1",
        "ATTR thread.name=main",
        "ATTR local.service=audit",
        "ATTR db.statement=CALL SCHEMA()",
        "ATTR db.type=sql",
        "ATTR db.url=jdbc:h2:mem:audit",
        "ATTR local.host=BROMBA",
        "ATTR local.pid=4340",
        "END +15004167 calls=1 flags=0x2108",
    };
}
