package com.jitlogic.zorka.instrument.db.infinispan;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@code ISPN_ASYNC} with the begin and end Probes of one Hot Rod generation: one Async Span and one metric record per
 * async call, begun by the first request and ended by its completion on another thread. The subclasses say which
 * generation the fake transport is of.
 */
public abstract class InfinispanAsyncCases extends InfinispanTestBase {

    private static final String[] ONE_STEP = {"getAsync", "putAsync", "putIfAbsentAsync", "replaceAsync",
        "removeAsync", "containsKeyAsync", "getWithMetadataAsync", "removeWithVersionAsync",
        "replaceWithVersionAsync"};

    /** Options of a scenario on the generation under test. */
    protected Map<String, Object> options(Object... kv) {
        return opts(kv);
    }

    private Map<String, Object> run(String op, Object... kv) {
        return async(op, options(kv));
    }

    /** A request of an untraced operation must not find a slot left over. */
    private void assertSlotEmpty() {
        int before = spans().size();
        run("putAllAsync");
        assertEquals(describe(out), before, spans().size());
    }

    @Test
    public void everySingleKeyAsyncOperationIsOneAsyncSpanEndedByTheResponse() {
        for (String op : ONE_STEP) {
            out.clear();
            Map<String, Object> r = run(op);

            assertEquals(op, Boolean.TRUE, r.get("open"));
            assertFalse(op + r, r.containsKey("error"));
            TraceRecord span = only();
            assertEquals("db", name(span.getMarker().getTraceId()));
            assertEquals("infinispan", attr(span, "db.system.name"));
            assertEquals(op, attr(span, "db.operation.name"));
            assertEquals("orders", attr(span, "db.collection.name"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertNotNull(op, attr(span, "process.pid"));
            assertFalse(isError(span));
            assertEquals(op, 1L, zabbix("db.client.calls[infinispan,," + op + ",orders]"));
        }
        assertEquals((long) ONE_STEP.length, zabbix("db.client.calls[]"));
        assertNoKeysOrValues();
        assertNoSpyErrors();
    }

    @Test
    public void aDelegatingCacheAndANearCacheMissGiveOneSpanNamedAfterTheOuterMethod() {
        run("getAsync", "wrap", "delegating");
        run("getAsync", "wrap", "near");

        assertEquals(describe(out), 2, spans().size());
        assertEquals("getAsync", attr(spans().get(1), "db.operation.name"));
        assertEquals(2L, zabbix("db.client.calls[infinispan,,getAsync,orders]"));
    }

    @Test
    public void aBulkOrComputeAsyncMethodAndANearCacheHitBeginNoSpan() {
        for (String op : new String[]{"putAllAsync", "getAllAsync", "sizeAsync", "clearAsync", "computeAsync",
            "computeIfAbsentAsync", "computeIfPresentAsync"}) {
            assertFalse(op, run(op).containsKey("error"));
        }
        run("getAsync", "wrap", "near", "hit", true);

        assertEquals(describe(out), 0, spans().size());
        assertEquals(0L, zabbix("db.client.calls[]"));
        assertSlotEmpty();
    }

    @Test
    public void aMethodThatThrowsBeforeItsSpanBeginsLeavesNoSlot() {
        IllegalStateException error = new IllegalStateException("client stopped");

        Map<String, Object> r = run("getAsync", "refuse", error);

        assertSame(error, r.get("error"));
        assertEquals(describe(out), 0, spans().size());
        assertEquals(0L, zabbix("db.client.calls[]"));
        assertSlotEmpty();
    }

    @Test
    public void aSecondCompletionEndsAndCountsNothingMore() {
        run("getAsync", "twice", true);

        assertEquals(describe(out), 1, spans().size());
        assertEquals(1L, zabbix("db.client.calls[]"));
    }

    @Test
    public void aFailedResponseMarksTheSpanAndTheMetric() {
        IllegalStateException error = new IllegalStateException("server error");

        Map<String, Object> r = run("putAsync", "failure", error);

        assertSame(error, r.get("error"));
        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.errors[infinispan]"));
        assertNoSpyErrors();
    }

    @Test
    public void theMessagesOfClientErrorsWithKeyAndValueAreLeftOff() {
        Map<String, Object> r = run("putAsync", "timeout", true);
        List<Object> ret = sync(java.util.Collections.singletonList("put"), options("timeout", true));

        assertTrue(String.valueOf(r.get("error")), String.valueOf(r.get("error")).contains("s3cret-value"));
        assertTrue(ret.toString(), ret.get(0).toString().contains("s3cret-value"));
        assertEquals(describe(out), 2, spans().size());
        for (TraceRecord span : spans()) {
            assertTrue(isError(span));
        }
        assertTrue(describe(out), describe(out).contains("exception=java.net.SocketTimeoutException"));
        assertNoKeysOrValues();
    }

    @Test
    public void theMessageOfAnotherSocketTimeoutIsKept() {
        run("putAsync", "failure", new java.net.SocketTimeoutException("read timed out"));

        assertTrue(describe(out), describe(out).contains("read timed out"));
    }

    @Test
    public void theSecondStepOfAConditionalOperationBeginsNoSpanOnTheResponseThread() {
        Map<String, Object> r = run("replaceAsyncIfSame", "conflicts", 1);

        assertEquals(r.toString(), Boolean.TRUE, r.get("result"));
        assertTrue(r.toString(), (Integer) r.get("requests") >= 4);
        TraceRecord span = only();
        assertEquals("replaceAsync", attr(span, "db.operation.name"));
        assertEquals(1L, zabbix("db.client.calls[]"));
        out.clear();
        run("removeAsyncIfSame");
        assertEquals("removeAsync", attr(only(), "db.operation.name"));
    }

    @Test
    public void theSecondStepOfASyncConditionalOrComputeOperationGivesNoSpanOfItsOwn() {
        sync(java.util.Arrays.asList("replaceIfSame", "removeIfSame", "compute", "computeIfAbsent",
            "computeIfPresent"), options("conflicts", 1));

        assertEquals(describe(out), 5, spans().size());
        assertEquals(5L, zabbix("db.client.calls[]"));
    }

    @Test
    public void aContinuationOfTheApplicationKeepsItsOwnSpan() {
        for (String op : new String[]{"getAsync", "replaceAsyncIfSame"}) {
            out.clear();
            Map<String, Object> r = run(op, "then", true);

            assertFalse(r.toString(), r.containsKey("error"));
            assertEquals(describe(out), 2, spans().size());
            assertEquals("putAsync", attr(spans().get(1), "db.operation.name"));
        }
    }

    @Test
    public void anAsyncCallInsideAGuardedSyncOperationBeginsNoAsyncSpan() {
        sync(java.util.Collections.singletonList("get"), options());

        assertEquals("get", attr(only(), "db.operation.name"));
        assertEquals(1L, zabbix("db.client.calls[]"));
    }

}
