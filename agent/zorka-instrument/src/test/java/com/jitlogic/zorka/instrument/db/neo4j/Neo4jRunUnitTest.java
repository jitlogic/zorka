package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** One {@code db} Span and one record per run of the driver, ended by the outcome on another thread. */
public class Neo4jRunUnitTest extends Neo4jTestBase {

    private static final String MATCH = "MATCH (n:T {k:$k}) RETURN n.v";
    private static final String SERIES = "[neo4j, null, MATCH, null, neo-1]";

    /** Auto-commit, transaction and rx runs, with the 5.x and 6.x signatures. */
    private static final String[] APIS = {"auto", "auto6", "rx", "rx6", "tx", "tx6", "tx-rx", "tx-rx6"};

    @Before
    public void startAgent() {
        start();
    }

    private TraceRecord assertOneRun(String api) {
        TraceRecord span = only();
        assertEquals(api, "neo4j", attr(span, "db.system.name"));
        assertEquals(api, MATCH, attr(span, "db.query.text"));
        assertEquals(api, "MATCH", attr(span, "db.operation.name"));
        assertEquals(api, "neo-1", attr(span, "server.address"));
        assertEquals(api, 7687, attr(span, "server.port"));
        assertEquals(api, "CLIENT", attr(span, "span.kind"));
        return span;
    }

    private void reset() {
        stopAgent();
        out.clear();
        start();
    }

    @Test
    public void everyKindOfRunIsOneSpanAndOneRecord() {
        for (String api : APIS) {
            run(api, false, MATCH, "success");

            TraceRecord span = assertOneRun(api);
            assertFalse(api, isError(span));
            assertNull(api, attr(span, "error.type"));
            assertEquals(api, Collections.singletonMap(SERIES, 1L), series());
            reset();
        }
    }

    @Test
    public void theSpanIsAChildOfTheSpanOfTheCallingThread() {
        for (String[] apis : new String[][] {APIS, APIS_A}) {
            for (String api : apis) {
                for (boolean onIoThread : new boolean[] {false, true}) {
                    call("request", (Runnable) () -> run(api, onIoThread, MATCH, "success"));

                    TraceRecord parent = records("test").get(0);
                    assertEquals(api, parent.getMarker().getDstate().getTraceIdHex(),
                        only().getMarker().getDstate().getTraceIdHex());
                    assertEquals(api, parent.getMarker().getDstate().getSpanId(),
                        only().getMarker().getDstate().getParentId());
                    out.clear();
                }
            }
        }
    }

    @Test
    public void aHandlerBuiltOnAnotherThreadStillGetsTheSpan() {
        for (String api : APIS) {
            run(api, true, MATCH, "success");

            assertOneRun(api);
            assertEquals(api, Collections.singletonMap(SERIES, 1L), series());
            reset();
        }
    }

    @Test
    public void aServerErrorMarksTheSpanWithItsStatusCode() {
        for (String api : APIS) {
            run(api, false, MATCH, "error");

            TraceRecord span = assertOneRun(api);
            assertTrue(api, isError(span));
            assertEquals(api, CLIENT_EXCEPTION, attr(span, "error.type"));
            assertEquals(api, "Neo.ClientError.Statement.SyntaxError", attr(span, "db.response.status_code"));
            assertEquals(api, Collections.singletonMap(SERIES + " " + CLIENT_EXCEPTION, 1L), series());
            reset();
        }
    }

    @Test
    public void anExceptionOfTheDriverItselfHasNoStatusCode() {
        run("auto", false, MATCH, "unavailable");

        TraceRecord span = only();
        assertEquals("org.neo4j.driver.exceptions.ServiceUnavailableException", attr(span, "error.type"));
        assertNull(attr(span, "db.response.status_code"));
    }

    @Test
    public void anIgnoredRunIsAnErrorOfTypeIgnored() {
        for (String api : APIS) {
            run(api, false, MATCH, "ignored");

            TraceRecord span = assertOneRun(api);
            assertTrue(api, isError(span));
            assertEquals(api, "ignored", attr(span, "error.type"));
            assertEquals(api, Collections.singletonMap(SERIES + " ignored", 1L), series());
            reset();
        }
    }

    @Test
    public void aLaterErrorOfTheResultRecordsNothing() {
        for (String api : APIS) {
            run(api, false, MATCH, "success", "error", "ignored");

            assertFalse(api, isError(only()));
            assertEquals(api, Collections.singletonMap(SERIES, 1L), series());
            reset();
        }
    }

    @Test
    public void aRunThatThrowsEndsItsSpanWithTheError() {
        for (String api : APIS) {
            call("failingRun", api, MATCH);

            TraceRecord span = only();
            assertTrue(api, isError(span));
            assertEquals(api, CLIENT_EXCEPTION, attr(span, "error.type"));
            assertEquals(api, "Neo.ClientError.Statement.SyntaxError", attr(span, "db.response.status_code"));
            assertNull(api, attr(span, "server.address"));
            assertEquals(api, Collections.singletonMap(
                "[neo4j, null, MATCH, null, null] " + CLIENT_EXCEPTION, 1L), series());
            reset();
        }
    }

    @Test
    public void twoEqualQueriesInFlightAreTwoSpans() {
        call("equalQueries", "auto", MATCH);

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertFalse(isError(spans.get(0)));
        assertTrue(isError(spans.get(1)));
    }

    /** Generation A: the same kinds of run, whose handler does not know its query. */
    private static final String[] APIS_A = {"a-auto", "a-rx", "a-tx", "a-tx-rx"};

    @Test
    public void everyKindOfRunOfGenerationAIsOneSpanAndOneRecord() {
        for (String api : APIS_A) {
            for (boolean onIoThread : new boolean[] {false, true}) {
                run(api, onIoThread, MATCH, "success");

                TraceRecord span = assertOneRun(api);
                assertFalse(api, isError(span));
                assertEquals(api, Collections.singletonMap(SERIES, 1L), series());
                reset();
            }
        }
    }

    @Test
    public void aFailureOfGenerationAMarksTheSpanWithItsStatusCode() {
        for (String api : APIS_A) {
            run(api, false, MATCH, "error", "success");

            TraceRecord span = assertOneRun(api);
            assertTrue(api, isError(span));
            assertEquals(api, CLIENT_EXCEPTION, attr(span, "error.type"));
            assertEquals(api, "Neo.ClientError.Statement.SyntaxError", attr(span, "db.response.status_code"));
            assertEquals(api, Collections.singletonMap(SERIES + " " + CLIENT_EXCEPTION, 1L), series());
            reset();
        }
    }

    @Test
    public void aRunThatNoSessionBeganMakesNoSpan() {
        call("routing", "CALL dbms.routing.getRoutingTable($routingContext)");

        assertEquals(0, spans().size());
        assertEquals(0, series().size());
    }

    @Test
    public void theThreadKeepsNoQueryAfterASendThatReturnsOrThrows() {
        for (String cypher : new String[] {MATCH, "broken"}) {
            call("handlerAfterSend", cypher);

            assertEquals(cypher, 0, spans().size());
            assertEquals(cypher, 0, series().size());
        }
    }

    @Test
    public void noProbeIsRegisteredWithTheGroupOrTheTracerOff() {
        for (String key : new String[] {"neo4j.instrument", "tracer"}) {
            stopAgent();
            start(key, "no");

            for (String sdef : f.sdefs().keySet()) {
                assertFalse(key + ": " + sdef, sdef.startsWith("NEO4J_"));
            }
        }
    }
}
