package com.jitlogic.zorka.instrument.db.hazelcast;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static java.util.Collections.singletonList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@code HZ_OP} through the fakes: one {@code db} Span and one metric record per outermost sync call. */
public class HazelcastSyncUnitTest extends HazelcastTestBase {

    private static final List<String> OPS = Arrays.asList("get", "put", "set", "remove", "delete", "containsKey",
        "putIfAbsent", "replace", "tryPut", "putTransient", "evict", "evictAll", "clear", "size", "getAll", "putAll",
        "keySet", "values", "entrySet", "executeOnKey", "executeOnKeys", "executeOnEntries");

    @Test
    public void everySyncOperationIsOneDbSpanNamedAfterTheMethodAndItsMap() {
        sync(OPS, opts());

        List<TraceRecord> spans = spans();
        assertEquals(describe(out), OPS.size(), spans.size());
        for (int i = 0; i < OPS.size(); i++) {
            TraceRecord span = spans.get(i);
            assertEquals("db", name(span.getMarker().getTraceId()));
            assertEquals("hazelcast", attr(span, "db.system.name"));
            assertEquals(OPS.get(i), attr(span, "db.operation.name"));
            assertEquals("orders", attr(span, "db.collection.name"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertFalse(isError(span));
        }
        assertEquals((long) OPS.size(), zabbix("db.client.calls[]"));
        assertEquals(1L, zabbix("db.client.calls[hazelcast,,get,orders]"));
        assertNoKeysOrValues();
        assertNoSpyErrors();
    }

    @Test
    public void anOverloadChainAndTheNearCacheSubclassGiveOneSpanPerCall() {
        sync(Arrays.asList("put", "set", "get"), opts("near", true));

        assertEquals(describe(out), 3, spans().size());
        assertEquals(1L, zabbix("db.client.calls[hazelcast,,put,orders]"));
        assertEquals(1L, zabbix("db.client.calls[hazelcast,,set,orders]"));
        assertEquals(1L, zabbix("db.client.calls[hazelcast,,get,orders]"));
    }

    @Test
    public void aThrownErrorReachesTheCallerAndMarksTheSpanAndTheMetric() {
        IllegalStateException error = new IllegalStateException("cluster down");

        List<Object> ret = sync(singletonList("get"), opts("error", error));

        assertSame(error, ret.get(0));
        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.errors[hazelcast]"));
        assertNoSpyErrors();
    }

    @Test
    public void aMapWhoseNameCannotBeReadGivesASpanWithoutTheCollection() {
        sync(singletonList("size"), opts("map", null));

        assertNull(attr(only(), "db.collection.name"));
        assertEquals(1L, zabbix("db.client.calls[]"));
        assertNoSpyErrors();
    }
}
