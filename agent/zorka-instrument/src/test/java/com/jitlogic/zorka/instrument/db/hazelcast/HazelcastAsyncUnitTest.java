package com.jitlogic.zorka.instrument.db.hazelcast;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static java.util.Collections.singletonList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@code HZ_ASYNC}, {@code HZ_INVOKE} and {@code HZ_DONE} through the fakes: one Async Span and one metric record per
 * single-key async call, begun before the request and ended by the response on another thread.
 */
public class HazelcastAsyncUnitTest extends HazelcastTestBase {

    private static final String[] OPS = {"getAsync", "putAsync", "setAsync", "removeAsync", "deleteAsync",
        "submitToKey"};

    /** Calls the next test makes must not find a slot left over: an untraced async request begins nothing. */
    private void assertSlotEmpty() {
        int before = spans().size();
        async("putAllAsync", opts());
        assertEquals(describe(out), before, spans().size());
    }

    @Test
    public void everySingleKeyAsyncOperationIsOneAsyncSpanEndedByTheResponse() {
        for (String op : OPS) {
            out.clear();
            Map<String, Object> r = async(op, opts());

            assertEquals(op, Boolean.TRUE, r.get("open"));
            assertFalse(op + r, r.containsKey("error"));
            TraceRecord span = only();
            assertEquals("db", name(span.getMarker().getTraceId()));
            assertEquals("hazelcast", attr(span, "db.system.name"));
            assertEquals(op, attr(span, "db.operation.name"));
            assertEquals("orders", attr(span, "db.collection.name"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertNotNull(op, attr(span, "process.pid"));
            assertFalse(isError(span));
            assertEquals(op, 1L, zabbix("db.client.calls[hazelcast,," + op + ",orders]"));
        }
        assertEquals((long) OPS.length, zabbix("db.client.calls[]"));
        assertNoKeysOrValues();
        assertNoSpyErrors();
    }

    @Test
    public void theBridgeOfAnAsyncMethodGivesOneSpan() {
        async("getAsyncBridge", opts("near", true));

        assertEquals("getAsync", attr(only(), "db.operation.name"));
    }

    @Test
    public void aSecondCompletionEndsAndCountsNothingMore() {
        async("getAsync", opts("twice", true));

        assertEquals(describe(out), 1, spans().size());
        assertEquals(1L, zabbix("db.client.calls[]"));
    }

    @Test
    public void aBulkAsyncMethodAndANearCacheHitBeginNoSpan() {
        async("putAllAsync", opts());
        async("getAsync", opts("near", true, "hit", true));

        assertEquals(describe(out), 0, spans().size());
        assertSlotEmpty();
        assertEquals(0L, zabbix("db.client.calls[]"));
    }

    @Test
    public void aRequestOfAnotherObjectBeforeTheMapRequestBeginsNothing() {
        async("getAsync", opts("partitionLookup", true));

        assertEquals("orders", attr(only(), "db.collection.name"));
        assertEquals(1L, zabbix("db.client.calls[]"));
    }

    @Test
    public void aFailureResponseMarksTheSpanAndTheMetric() {
        IllegalStateException error = new IllegalStateException("member left");

        Map<String, Object> r = async("putAsync", opts("failure", error));

        assertSame(error, r.get("error"));
        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.errors[hazelcast]"));
        assertNoSpyErrors();
    }

    @Test
    public void aRequestThatCannotBeSentEndsTheSpanInsideInvoke() {
        Map<String, Object> r = async("getAsync", opts("unreachable", new IllegalStateException("no connection")));

        assertEquals(Boolean.FALSE, r.get("open"));
        assertTrue(isError(only()));
        assertEquals(1L, zabbix("db.client.errors[hazelcast]"));
        assertSlotEmpty();
    }

    @Test
    public void anInvokeThatThrowsEndsTheSpanWithTheErrorOfTheMethod() {
        IllegalStateException error = new IllegalStateException("too many calls");

        Map<String, Object> r = async("getAsync", opts("refuse", error));

        assertSame(error, r.get("error"));
        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.calls[]"));
        assertEquals(1L, zabbix("db.client.errors[hazelcast]"));
        assertSlotEmpty();
    }

    @Test
    public void aMethodThatThrowsBeforeItsSpanBeginsLeavesNoSlot() {
        IllegalStateException error = new IllegalStateException("too many calls");

        // the request refused is that of another object, so the call of the map has no Span yet
        Map<String, Object> r = async("getAsync", opts("partitionLookup", true, "refuse", error));

        assertSame(error, r.get("error"));
        assertEquals(describe(out), 0, spans().size());
        assertEquals(0L, zabbix("db.client.calls[]"));
        assertSlotEmpty();
    }

    @Test
    public void theSyncRequestOfASyncCallBeginsNoAsyncSpan() {
        List<Object> ret = sync(singletonList("get"), opts());

        assertNull(ret.get(0));
        assertEquals(describe(out), 1, spans().size());
    }
}
