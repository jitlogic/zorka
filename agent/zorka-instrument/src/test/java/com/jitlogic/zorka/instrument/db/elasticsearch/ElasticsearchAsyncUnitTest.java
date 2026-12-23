package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Async calls: one Async Span, begun on the caller's thread and ended on another, counted once. */
public class ElasticsearchAsyncUnitTest extends ElasticsearchTestBase {

    private static final String PATH = "/idx/_doc/secret-id";

    private void answer(int status) {
        Wire.answer.status = status;
        Wire.answer.cluster = "blue";
        Wire.answer.body = "answer";
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<Object> async(String client, String id, String method, String path) {
        return (CompletableFuture<Object>) call("async", client, id, method, path);
    }

    private static Throwable failure(CompletableFuture<Object> future) throws InterruptedException {
        try {
            future.get();
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        }
    }

    private void clean() {
        assertNull("the thread's slot is left behind", slot());
        assertNothingSecret();
        assertNoSpyErrors();
    }

    @Test
    public void anAsyncCallIsOneAsyncSpanFromTheCallToTheListener() throws Exception {
        start();
        answer(200);
        for (String client : CLIENTS) {
            out.clear();
            CompletableFuture<Object> future = async(client, "es/search", "POST", "/idx/_search");
            assertNull(slot());
            assertEquals(describe(), 0, spans().size());
            Wire.complete();
            assertEquals("answer", future.get());

            TraceRecord span = onlySpan();
            Map<String, Object> attrs = attrs(span);
            assertEquals("db", type(span));
            assertEquals("search", attrs.get("db.operation.name"));
            assertEquals("POST", attrs.get("http.request.method"));
            assertEquals("idx", attrs.get("db.collection.name"));
            assertEquals("svc", attrs.get("server.address"));
            assertEquals(8080, attrs.get("server.port"));
            assertEquals("200", attrs.get("db.response.status_code"));
            assertEquals("blue", attrs.get("db.namespace"));
            assertEquals("CLIENT", attrs.get("span.kind"));
            assertNull(attrs.get("error.type"));
            assertFalse(isError(span));
        }
        assertEquals(3L, zabbix("db.client.calls[]"));
        assertEquals(3L, zabbix("db.client.calls[elasticsearch,blue,search,idx,svc]"));
        assertEquals(0L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void anAsyncBulkHasItsBatchSizeAndNoFailedItems() throws Exception {
        start();
        answer(200);
        Wire.answer.body = call("bulkResponse", 20, 5);
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> future = (CompletableFuture<Object>) call("bulkAsync", "9x", 20);
        Wire.complete();
        future.get();

        Map<String, Object> attrs = attrs(onlySpan());
        assertEquals("bulk", attrs.get("db.operation.name"));
        assertEquals(20, attrs.get("db.operation.batch.size"));
        assertNull(attrs.get("elasticsearch.bulk.failed_items"));
        clean();
    }

    @Test
    public void aCallOfTheLowLevelClientAloneIsAnAsyncSpanNamedByTheHttpMethod() {
        start();
        answer(201);
        AtomicInteger done = new AtomicInteger();
        for (String client : new String[] {"8x", "9x"}) {
            out.clear();
            call("rawAsync", client, "PUT", PATH, (Runnable) done::incrementAndGet);
            Wire.complete();

            Map<String, Object> attrs = attrs(onlySpan());
            assertEquals("PUT", attrs.get("db.operation.name"));
            assertEquals("idx", attrs.get("db.collection.name"));
            assertEquals("201", attrs.get("db.response.status_code"));
        }
        assertEquals("the application's listener runs as before", 2, done.get());
        assertEquals(2L, zabbix("db.client.calls[elasticsearch,blue,PUT,idx,svc]"));
        assertEquals(2L, zabbix("db.client.calls[]"));
        clean();
    }

    @Test
    public void aStatusFrom400UpThroughOnSuccessIsTheErrorType() throws Exception {
        start();
        answer(404);
        CompletableFuture<Object> future = async("9x", "es/get", "GET", PATH);
        Wire.complete();
        assertEquals("answer", future.get());

        Map<String, Object> attrs = attrs(onlySpan());
        assertEquals("404", attrs.get("error.type"));
        assertEquals("404", attrs.get("db.response.status_code"));
        assertFalse("an Async Span marked failed would force the trace to be submitted", isError(onlySpan()));
        assertEquals(1L, zabbix("db.client.errors[elasticsearch,blue,get]"));
        clean();
    }

    @Test
    public void onFailureGivesTheStatusOfAResponseExceptionOrTheExceptionClass() throws Exception {
        start();
        answer(409);
        Wire.answer.responseException = true;
        for (String client : new String[] {"8x", "9x"}) {
            out.clear();
            CompletableFuture<Object> future = async(client, "es/index", "PUT", PATH);
            Wire.complete();
            assertTrue(failure(future).getClass().getName().endsWith("ResponseException"));

            TraceRecord span = onlySpan();
            assertEquals("409", attrs(span).get("error.type"));
            assertEquals("svc", attrs(span).get("server.address"));
            assertTrue(isError(span));
            assertNotNull(span.getException());
        }

        Wire.answer.failure = new IOException("refused");
        out.clear();
        CompletableFuture<Object> future = async("8.5", "es/search", "POST", "/idx/_search");
        Wire.complete();
        assertSame(Wire.answer.failure, failure(future));
        assertEquals("java.io.IOException", attrs(onlySpan()).get("error.type"));
        assertNull(attrs(onlySpan()).get("db.response.status_code"));
        assertEquals(3L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void aFailureOnTheCallersThreadInsidePerformRequestAsyncEndsTheSpan() throws Exception {
        start();
        Wire.answer.failInCaller = true;
        Wire.answer.failure = new IOException("no node");
        CompletableFuture<Object> future = async("9x", "es/search", "POST", "/idx/_search");

        assertSame(Wire.answer.failure, failure(future));
        assertEquals("java.io.IOException", attrs(onlySpan()).get("error.type"));
        assertEquals(1L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void aSecondCompletionRecordsNothing() {
        start();
        answer(200);
        final AtomicInteger done = new AtomicInteger();
        call("rawAsync", "8x", "GET", PATH, (Runnable) done::incrementAndGet);
        Runnable completion = Wire.PENDING.peek();
        Wire.complete();
        Wire.PENDING.add(completion);
        Wire.complete();

        assertEquals(2, done.get());
        assertEquals(describe(), 1, spans().size());
        assertEquals(1L, zabbix("db.client.calls[]"));
        clean();
    }

    @Test
    public void anAsyncLowLevelCallUnderASyncOperationAddsNoSpan() {
        start();
        answer(200);
        // the Java client's RetryConfig (9.5): performRequest waits for performRequestAsync
        for (String client : new String[] {"8x", "9x"}) {
            out.clear();
            assertEquals("answer", call("retryingSync", client, "es/search", "POST", "/idx/_search"));
            Wire.complete();

            Map<String, Object> attrs = attrs(onlySpan());
            assertEquals("search", attrs.get("db.operation.name"));
            assertEquals("idx", attrs.get("db.collection.name"));
        }
        assertEquals(2L, zabbix("db.client.calls[]"));
        clean();
    }
}
