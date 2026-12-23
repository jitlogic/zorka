package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * With the real Modules {@code http} and {@code apache/httpclient}, whose async begin points run beneath both
 * low-level clients: the Elasticsearch {@code db} Span is the only client Span of a request.
 */
public class ElasticsearchNoHttpSpanUnitTest extends ElasticsearchTestBase {

    @Before
    public void startWithHttp() {
        start(new String[] {"http", "apache/httpclient", "db/elasticsearch"});
        Wire.answer.body = "answer";
    }

    private static List<ApacheFakes.Message> sent() {
        synchronized (Wire.SENT) {
            return new ArrayList<ApacheFakes.Message>(Wire.SENT);
        }
    }

    /** No {@code http} Span, no trace header on any request and no {@code http.client} record. */
    private void assertNoHttp(int requests) {
        synchronized (out) {
            for (TraceRecord r : out) {
                assertEquals(describe(), "db", type(r));
            }
        }
        assertEquals(requests, sent().size());
        for (ApacheFakes.Message request : sent()) {
            assertNull(request.value("traceparent"));
        }
        assertEquals(0L, zabbix("http.client.calls[]"));
        assertNoSpyErrors();
    }

    @Test
    public void theApacheFakesAreTracedOutsideAnElasticsearchClient() {
        for (String client : new String[] {"8x", "9x"}) {
            call("apache", client, "GET", "/other");
        }
        assertEquals(2, sent().size());
        for (ApacheFakes.Message request : sent()) {
            assertNotNull("the begin point of apache/httpclient did not run", request.value("traceparent"));
        }
    }

    @Test
    public void syncCallsMakeNoHttpSpan() {
        for (String client : CLIENTS) {
            call("sync", client, "es/search", "POST", "/idx/_search");
        }
        call("raw", "8x", "GET", "/idx/_doc/1");
        call("raw", "9x", "GET", "/idx/_doc/1");

        assertEquals(describe(), 5, spans().size());
        assertNoHttp(5);
    }

    @Test
    public void asyncCallsAndTheirRetriesOnTheIoThreadMakeNoHttpSpan() {
        AtomicInteger done = new AtomicInteger();
        for (String client : CLIENTS) {
            Wire.answer.retries = 2;
            call("async", client, "es/search", "POST", "/idx/_search");
            Wire.complete();
        }
        for (String client : new String[] {"8x", "9x"}) {
            Wire.answer.retries = 1;
            call("rawAsync", client, "GET", "/idx/_doc/1", (Runnable) done::incrementAndGet);
            Wire.complete();
        }

        assertEquals(2, done.get());
        assertEquals(describe(), 5, spans().size());
        assertNoHttp(3 * 3 + 2 * 2);
    }

    @Test
    public void theThreadIsUncoveredAfterEveryCall() {
        Wire.answer.failure = new java.io.IOException("refused");
        assertNotNull(thrown("sync", "8x", "es/search", "POST", "/idx/_search"));
        assertFalse(covered());
        assertNotNull(thrown("raw", "9x", "GET", "/idx/_doc/1"));
        assertFalse(covered());
        Wire.reset();
        call("apache", "8x", "GET", "/other");

        assertNotNull(sent().get(0).value("traceparent"));
    }

    /** Completes the pending attempts and checks the I/O thread that ran them, retries included. */
    private void completeUncovered() {
        Wire.complete(() -> assertFalse("the I/O thread is left covered", covered()));
    }

    /** A slot left behind would silently end HTTP client tracing on a pooled thread. */
    @Test
    public void noThreadStaysCoveredAfterAnAsyncCallOrARetry() {
        Runnable done = () -> {
        };
        for (String client : CLIENTS) {
            Wire.answer.retries = 2;
            call("async", client, "es/search", "POST", "/idx/_search");
            assertFalse(covered());
            completeUncovered();
        }
        for (String client : new String[] {"8x", "9x"}) {
            Wire.answer.retries = 1;
            call("rawAsync", client, "GET", "/idx/_doc/1", done);
            assertFalse(covered());
            completeUncovered();
        }

        Wire.answer.failInCaller = true;
        Wire.answer.failure = new java.io.IOException("no node");
        for (String client : new String[] {"8x", "9x"}) {
            call("async", client, "es/search", "POST", "/idx/_search");
            assertFalse(covered());
            call("rawAsync", client, "GET", "/idx/_doc/1", done);
            assertFalse(covered());
        }
        assertNoSpyErrors();
    }
}
