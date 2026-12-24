/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The Async Span of a statement on r2dbc-postgresql. */
public class R2dbcPostgresqlUnitTest extends R2dbcTestBase {

    private static final String SELECT = "SELECT * FROM item";
    private static final String SELECT_ONE = "SELECT * FROM item WHERE id = $1";
    private static final String INSERT = "INSERT INTO item VALUES ($1)";
    private static final String SERIES = "[postgresql, shop, SELECT, null, pg-1]";

    @Test
    public void aStatementWithoutParametersIsOneSpanFromSubscriptionToReadyForQuery() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);

            steps(s, "sql:" + SELECT, "execute", "subscribe");
            assertEquals("result row row", io(s, "row", "row"));
            assertEquals("open until the server is ready", 0, spans().size());
            assertEquals("result row row complete", io(s, "ready"));

            TraceRecord span = onlySpan("complete");
            assertEquals("postgresql", attr(span, "db.system.name"));
            assertEquals(SELECT, attr(span, "db.query.text"));
            assertEquals("SELECT", attr(span, "db.operation.name"));
            assertEquals("shop", attr(span, "db.namespace"));
            assertEquals("pg-1", attr(span, "server.address"));
            assertEquals(5432, attr(span, "server.port"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertNull(attr(span, "db.operation.batch.size"));
            assertNull(attr(span, "spring.r2dbc.api"));
            assertEquals(Collections.singletonMap(SERIES, 1L), series());
        }
    }

    @Test
    public void aStatementWithParametersBeginsWhenItsResultIsConsumed() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);

            steps(s, "sql:" + SELECT_ONE, "bind:secret", "execute", "subscribe");
            assertEquals("result row complete", io(s, "row", "ready"));

            TraceRecord span = onlySpan("complete");
            assertEquals(SELECT_ONE, attr(span, "db.query.text"));
            assertNull(attr(span, "db.operation.batch.size"));
        }
    }

    @Test
    public void theTextIsTheSqlTheDriverSends() {
        Object s = open("pg-1.1");
        steps(s, "sql:" + INSERT, "generated:id", "bind:1", "execute", "subscribe", "ready");

        assertEquals(INSERT + " RETURNING id", attr(onlySpan("complete"), "db.query.text"));
    }

    @Test
    public void aBatchIsOneSpanOfTheJoinedSql() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "batch:DELETE FROM a|DELETE FROM b", "execute", "subscribe", "ready");

            TraceRecord span = onlySpan("complete");
            assertEquals("DELETE FROM a; DELETE FROM b", attr(span, "db.query.text"));
            assertEquals("BATCH DELETE", attr(span, "db.operation.name"));
            assertEquals(2, attr(span, "db.operation.batch.size"));
        }
    }

    @Test
    public void aMixedBatchHasNoCommonOperation() {
        Object s = open("pg-1.0");
        steps(s, "batch:DELETE FROM a|INSERT INTO b VALUES (1)|DELETE FROM c", "execute", "subscribe", "ready");

        TraceRecord span = onlySpan("complete");
        assertEquals("BATCH", attr(span, "db.operation.name"));
        assertEquals(3, attr(span, "db.operation.batch.size"));
    }

    @Test
    public void twoBindingsAreOneSpanOverBothRequests() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);

            steps(s, "sql:" + INSERT, "bind:1", "add", "bind:2", "execute", "subscribe");
            io(s, "ready");
            assertEquals("the second binding is still running", 0, spans().size());
            assertEquals("result result complete", io(s, "ready"));

            TraceRecord span = onlySpan("complete");
            assertEquals("BATCH INSERT", attr(span, "db.operation.name"));
            assertEquals(2, attr(span, "db.operation.batch.size"));
            assertEquals(INSERT, attr(span, "db.query.text"));
        }
    }

    /** The driver makes the first binding with it, as {@code bind} would. */
    @Test
    public void anAddBeforeTheFirstBindIsNoBindingMore() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "sql:" + INSERT, "add", "bind:1", "add", "bind:2", "execute", "subscribe", "ready", "ready");

            assertEquals(2, attr(onlySpan("complete"), "db.operation.batch.size"));
        }
    }

    /**
     * What the agent remembers must not depend on when the garbage collector runs: a request takes with it what it
     * alone needed, so the maps have room for the second round of requests. They hold here just what a further
     * subscription needs: three objects of a statement without parameters; one of another, and one more for the
     * request that runs.
     */
    @Test
    public void manyFinishedStatementsStillReferredToHaveEachItsSpan() {
        int n = 20;
        for (String[] end : new String[][] {{"ready"}, {"row", "cancel", "ready"}, {"error:42601", "ready"}, {"lost"}}) {
            for (String[] sql : new String[][] {{"sql:" + SELECT}, {"sql:" + SELECT_ONE, "bind:1"}}) {
                String which = end[0] + " " + sql[0];
                restartLimited(sql.length == 1 ? 3 * n : n + 1);
                long before = overflow();
                List<Object> held = new ArrayList<Object>();
                for (int i = 0; i < n; i++) {
                    Object s = open("pg-1.1");
                    held.add(s);
                    steps(s, sql);
                    steps(s, "execute");
                }
                for (int round = 1; round <= 2; round++) {
                    for (Object s : held) {
                        steps(s, "subscribe");
                        steps(s, end);
                    }
                    assertEquals(which, round * n, spans().size());
                    assertEquals(which, round * n, calls());
                }
                assertEquals(which, before, overflow());
            }
        }
    }

    @Test
    public void aStatementThatFindsNoPlaceIsCounted() {
        restartLimited(3);
        Object held = open("pg-1.1"), refused = open("pg-1.1");
        steps(held, "sql:" + SELECT, "execute", "subscribe", "ready");
        assertEquals(1, spans().size());
        long before = overflow();

        steps(refused, "sql:" + SELECT, "execute", "subscribe", "ready");

        assertEquals(1, spans().size());
        assertEquals(1, calls());
        assertTrue(overflow() > before);
        steps(held, "subscribe", "ready");
        assertEquals("the first is still known", 2, spans().size());
    }

    /** Here the outer publisher of the statement is refused: its cancel would not be seen. */
    @Test
    public void aStatementRefusedInPartHasNoSpan() {
        restartLimited(2);
        Object s = open("pg-1.1");
        long before = overflow();

        steps(s, "sql:" + SELECT, "execute", "subscribe", "row", "cancel", "ready");

        assertEquals(0, spans().size());
        assertEquals(0, calls());
        assertTrue(overflow() > before);
    }

    /** Each connection and statement refused counts, not only what costs a Span. */
    @Test
    public void aRefusedConnectionIsCountedToo() {
        R2dbcSpans spans = restartLimited(1);
        spans.driver(madeUpDriver());
        List<Object> held = Arrays.asList(new Object(), new Object(), new Object(), new Object());
        Object statement = held.get(1), refused = held.get(3);
        spans.created(held.get(0), statement, SELECT);
        long before = overflow();

        spans.created(held.get(2), refused, SELECT);

        assertEquals("the connection and its statement", 2, overflow() - before);
        assertNotNull(spans.statement(statement));
        assertNull(spans.statement(refused));
        assertEquals(4, held.size());
    }

    private static R2dbcDriver madeUpDriver() {
        return new R2dbcDriver("java.lang.Object", "postgresql") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
            }
        };
    }

    /** Leaves the frame of this thread with an execution of a made-up driver. */
    private static void startExecution(R2dbcSpans spans, Map<String, Object> rec, Object statement) {
        spans.driver(madeUpDriver());
        spans.created(new Object(), statement, SELECT);
        spans.execute(rec, statement);
    }

    /** The copy that one statement of a batch is sent as, bound to its request without a subscription. */
    @Test
    public void aStatementSentAloneOfARefusedExecutionHasNoSpan() {
        R2dbcSpans spans = restartLimited(1);
        Object statement = new Object(), flux = new Object();
        List<Object> fillers = new ArrayList<Object>(Arrays.asList(new Object()));
        Map<String, Object> rec = new HashMap<String, Object>();
        startExecution(spans, rec, statement);
        spans.assembled(fillers.get(0));
        spans.assembled(new Object()); // refused

        fillers.clear();
        collect();
        spans.assembled(flux, SELECT);
        assertNotNull(spans.execution(flux));

        assertFalse(spans.request(new HashMap<String, Object>(), new Object(), spans.execution(flux)));
    }

    /** Step by step, since room cannot be made in the middle of one {@code execute()}. */
    @Test
    public void aRefusedFactoryCostsTheSpanThoughALaterObjectFindsRoom() {
        R2dbcSpans spans = restartLimited(2);
        Object statement = new Object(), factory = new Object(), flux = new Object(), subscriber = new Object();
        List<Object> fillers = new ArrayList<Object>(Arrays.asList(new Object(), new Object()));
        Map<String, Object> rec = new HashMap<String, Object>();
        startExecution(spans, rec, statement);
        spans.assembled(fillers.get(0));
        spans.assembled(fillers.get(1));
        long before = overflow();
        spans.owned(factory, SELECT);
        assertEquals("the factory", 1, overflow() - before);

        fillers.remove(0);
        collect();
        spans.assembled(flux);
        assertNotNull(spans.execution(flux));
        spans.leave(R2dbcSpans.EXECUTION).process(rec);
        spans.subscribe(rec, flux, subscriber);

        assertFalse(spans.request(new HashMap<String, Object>(), new Object()));
        assertEquals(1, fillers.size());
    }

    @Test
    public void aRefusedSubscriberCostsTheSpanThoughItsRequestFindsRoom() {
        R2dbcSpans spans = restartLimited(2);
        Object statement = new Object(), flux = new Object(), subscriber = new Object();
        List<Object> earlier = new ArrayList<Object>(Arrays.asList(new Object(), new Object()));
        Map<String, Object> rec = new HashMap<String, Object>();
        startExecution(spans, rec, statement);
        spans.assembled(flux);
        spans.leave(R2dbcSpans.EXECUTION).process(rec);
        for (Object s : earlier) {
            spans.subscribe(rec, flux, s);
            spans.leave(R2dbcSpans.LINK).process(rec);
        }
        long before = overflow();
        spans.subscribe(rec, flux, subscriber);
        assertEquals("the subscriber", 1, overflow() - before);

        earlier.clear();
        collect();

        assertFalse(spans.request(new HashMap<String, Object>(), new Object()));
        assertEquals("the request found room", 1, overflow() - before);
    }

    /** A Span that began with the second request would wait for the first one too. */
    @Test
    public void aRefusedRequestCostsTheSpanOfTheBindingsAfterIt() {
        R2dbcSpans spans = restartLimited(2);
        Object statement = new Object(), flux = new Object(), subscriber = new Object();
        List<Object> earlier = new ArrayList<Object>(Arrays.asList(new Object()));
        Map<String, Object> rec = new HashMap<String, Object>();
        startExecution(spans, rec, statement);
        spans.frame().execution.bindings(2);
        spans.frame().execution.requestPerBinding();
        spans.assembled(flux);
        spans.leave(R2dbcSpans.EXECUTION).process(rec);
        spans.subscribe(rec, flux, earlier.get(0));
        spans.leave(R2dbcSpans.LINK).process(rec);
        spans.subscribe(rec, flux, subscriber);
        long before = overflow();
        assertFalse(spans.request(new HashMap<String, Object>(), new Object()));
        assertEquals("the first request", 1, overflow() - before);

        earlier.clear();
        collect();

        assertFalse(spans.request(new HashMap<String, Object>(), new Object()));
        assertEquals("the request found room", 1, overflow() - before);
    }

    /** Step by step, since the time between the two halves of a begin is too short to hit. */
    @Test
    public void aCancelWhileTheSpanBeginsEndsItWithItsRequest() throws Exception {
        R2dbcSpans spans = restartLimited(10);
        Object statement = new Object(), flux = new Object(), subscriber = new Object(), request = new Object();
        Map<String, Object> rec = new HashMap<String, Object>();
        startExecution(spans, rec, statement);
        spans.assembled(flux);
        spans.leave(R2dbcSpans.EXECUTION).process(rec);
        spans.subscribe(rec, flux, subscriber);

        Map<String, Object> begin = new HashMap<String, Object>();
        assertTrue(spans.request(begin, request));
        assertFalse("not begun yet", spans.cancelled(new HashMap<String, Object>(), subscriber));
        spans.begin().process(begin);
        spans.opened(request);
        spans.leave(R2dbcSpans.LINK).process(rec);
        Map<String, Object> end = new HashMap<String, Object>();
        assertTrue(spans.completed(end, request));
        spans.end().process(end);

        onlySpan("cancel");
    }

    /** The agent alone holds the function here: it must not get lost before the Span has its context, nor stay after. */
    @Test
    public void theFunctionIsHeldUntilTheSpanBegins() throws Exception {
        R2dbcSpans spans = restartLimited(10);
        Object statement = new Object(), factory = new Object(), subscriber = new Object(), request = new Object();
        Map<String, Object> rec = new HashMap<String, Object>();
        WeakReference<Object> function = new WeakReference<Object>(new Object());
        spans.frame().function = function.get();
        startExecution(spans, rec, statement);
        spans.frame().function = null;
        spans.owned(factory, SELECT);
        spans.leave(R2dbcSpans.EXECUTION).process(rec);
        spans.subscribe(rec, factory, subscriber);
        collect();
        assertNotNull("not begun yet", function.get());

        Map<String, Object> begin = new HashMap<String, Object>();
        assertTrue(spans.request(begin, request));
        assertSame("for the begin", function.get(), begin.get(R2dbcSpans.PARENT));
        spans.begin().process(begin);
        spans.opened(request);
        begin.clear();
        spans.leave(R2dbcSpans.LINK).process(rec);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (function.get() != null && System.nanoTime() < deadline) {
            collect();
        }
        assertNull("the Span is still open", function.get());
        assertEquals(0, spans().size());

        Map<String, Object> end = new HashMap<String, Object>();
        assertTrue(spans.completed(end, request));
        spans.end().process(end);
        onlySpan("complete");
        assertNotNull(spans.execution(factory));
    }

    @Test
    public void anErrorInTheSecondBindingEndsTheOneSpan() {
        Object s = open("pg-1.1");
        steps(s, "sql:" + INSERT, "bind:1", "add", "bind:2", "execute", "subscribe", "ready", "error:23505", "ready");

        TraceRecord span = onlySpan();
        assertEquals("error", attr(span, "zorka.db.async.outcome"));
        assertEquals("23505", attr(span, "db.response.status_code"));
        assertEquals(1, calls());
    }

    /** The driver makes one request for a statement without parameters, whatever was added. */
    @Test
    public void addOnAStatementWithoutParametersStillEndsWithItsOneRequest() {
        Object s = open("pg-1.1");
        steps(s, "sql:" + SELECT, "add", "execute", "subscribe", "row", "ready");

        onlySpan("complete");
    }

    @Test
    public void aCancelEndsTheSpanWhileTheDriverDrainsTheRows() {
        for (String kind : POSTGRES) {
            for (String[] sql : new String[][] {{"sql:" + SELECT}, {"sql:" + SELECT_ONE, "bind:1"}}) {
                restart(true);
                Object s = open(kind);
                steps(s, sql);
                steps(s, "execute", "subscribe");
                assertEquals("result row", io(s, "row", "cancel"));
                onlySpan("cancel");
                assertEquals("the application sees no more", "result row", io(s, "row", "row", "ready"));
                onlySpan("cancel");
            }
        }
    }

    private void assertServerError(String kind, String subscribe, String... sql) {
        restart(true);
        Object s = open(kind);
        steps(s, sql);
        steps(s, "execute", subscribe);
        String seen = io(s, "error:42601", "ready");
        assertTrue(seen, seen.contains("R2dbcBadGrammarException: [42601]"));

        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals("error", attr(span, "zorka.db.async.outcome"));
        assertEquals("42601", attr(span, "db.response.status_code"));
        assertEquals("42601", attr(span, "error.type"));
        assertNull(span.getException());
        assertEquals(Collections.singletonMap(SERIES + " 42601", 1L), series());
    }

    @Test
    public void anErrorOfTheServerHasItsSqlStateAndNoException() {
        for (String kind : POSTGRES) {
            assertServerError(kind, "subscribe", "sql:" + SELECT);
            assertServerError(kind, "subscribe", "sql:" + SELECT_ONE, "bind:1");
        }
    }

    /** {@code Result.flatMap} asks the factory for the exception of an error segment. */
    @Test
    public void anErrorReadAsASegmentCountsToo() {
        for (String kind : POSTGRES) {
            assertServerError(kind, "subscribe-segments", "sql:" + SELECT);
        }
    }

    @Test
    public void anErrorTheDriverRecoversFromIsNone() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "sql:" + SELECT_ONE, "bind:1", "execute", "subscribe");
            assertEquals("result row complete", io(s, "reprepare", "row", "ready"));

            onlySpan("complete");
        }
    }

    @Test
    public void aLostConnectionIsAnErrorWithItsException() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "sql:" + SELECT, "execute", "subscribe");
            io(s, "lost");

            TraceRecord span = onlySpan();
            assertTrue(isError(span));
            assertEquals("error", attr(span, "zorka.db.async.outcome"));
            assertEquals("java.io.UncheckedIOException", attr(span, "error.type"));
            assertNull(attr(span, "db.response.status_code"));
            assertNotNull(span.getException());
            assertEquals(Collections.singletonMap(SERIES + " java.io.UncheckedIOException", 1L), series());
        }
    }

    @Test
    public void ofACancelAndACompletionThatRaceOneEndsTheSpan() throws Exception {
        Object s = open("pg-1.1");
        for (int i = 1; i <= 200; i++) {
            steps(s, "sql:" + SELECT, "execute", "subscribe", "row");
            CyclicBarrier barrier = new CyclicBarrier(2);
            Thread canceller = new Thread(() -> {
                try {
                    barrier.await();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                steps(s, "cancel");
            });
            canceller.start();
            barrier.await();
            steps(s, "ready");
            canceller.join(10000);

            assertEquals(i, spans().size());
            assertEquals(i, calls());
        }
        for (TraceRecord span : spans()) {
            Object outcome = attr(span, "zorka.db.async.outcome");
            assertTrue("" + outcome, "cancel".equals(outcome) || "complete".equals(outcome));
        }
    }

    @Test
    public void aStatementSubscribedToTwiceIsTwoSpans() {
        for (String[] sql : new String[][] {{"sql:" + SELECT}, {"sql:" + SELECT_ONE, "bind:1"},
            {"sql:" + INSERT, "bind:1", "add", "bind:2"}}) {
            restart(true);
            Object s = open("pg-1.0");
            String[] ready = sql.length == 4 ? new String[] {"ready", "ready"} : new String[] {"ready"};
            steps(s, sql);
            steps(s, "execute", "subscribe");
            steps(s, ready);
            steps(s, "subscribe");
            steps(s, ready);

            assertEquals(2, spans().size());
            assertEquals(2, calls());
        }
    }

    @Test
    public void transactionControlHasNoSpan() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "begin", "ready");
            assertEquals(0, spans().size());
            steps(s, "sql:" + SELECT, "execute", "subscribe", "ready", "begin", "ready");
            onlySpan("complete");
        }
    }

    @Test
    public void whatTheDriverAsksOnANewConnectionHasNoSpan() {
        for (String kind : POSTGRES) {
            restart(true);
            Object s = open(kind);
            steps(s, "connect");
            assertEquals(0, spans().size());
            assertEquals(0, calls());
            steps(s, "sql:" + SELECT, "execute", "subscribe", "ready");
            onlySpan("complete");
        }
    }

    @Test
    public void anExecuteThatThrowsLeavesNothingForTheNextRequest() {
        Object s = open("pg-1.1");
        try {
            steps(s, "sql:" + SELECT_ONE, "execute"); // nothing bound
        } catch (IllegalStateException e) {
            assertEquals("No parameters have been bound", e.getMessage());
            steps(s, "begin", "ready");
            assertEquals(0, spans().size());
            return;
        }
        throw new AssertionError("no exception");
    }

    @Test
    public void statementsOpenAtOnceKeepTheirSql() {
        Object a = open("pg-1.1");
        Object b = open("pg-1.1");
        steps(a, "sql:" + SELECT, "execute");
        steps(b, "sql:DELETE FROM b", "execute");
        steps(a, "subscribe");
        steps(b, "subscribe");
        io(b, "ready");
        io(a, "ready");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("DELETE FROM b", attr(spans.get(0), "db.query.text"));
        assertEquals(SELECT, attr(spans.get(1), "db.query.text"));
    }
}
