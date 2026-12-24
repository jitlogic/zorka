package com.jitlogic.zorka.instrument.db.infinispan;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static java.util.Collections.singletonList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@code ISPN_OP} through the fakes: one {@code db} Span and one metric record per outermost sync call. */
public class InfinispanSyncUnitTest extends InfinispanTestBase {

    private static final List<String> OPS = Arrays.asList("get", "put", "putIfAbsent", "replace", "replaceIfSame",
        "remove", "removeIfSame", "containsKey", "getWithMetadata", "replaceWithVersion", "removeWithVersion",
        "compute", "computeIfAbsent", "computeIfPresent", "putAll", "getAll", "size", "clear");

    @Test
    public void everySyncOperationOverItsAsyncFormIsOneDbSpanAndOneRecord() {
        sync(OPS, opts());

        List<TraceRecord> spans = spans();
        assertEquals(describe(out), OPS.size(), spans.size());
        for (int i = 0; i < OPS.size(); i++) {
            TraceRecord span = spans.get(i);
            assertEquals("db", name(span.getMarker().getTraceId()));
            assertEquals("infinispan", attr(span, "db.system.name"));
            assertEquals(OPS.get(i).replace("IfSame", ""), attr(span, "db.operation.name"));
            assertEquals("orders", attr(span, "db.collection.name"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertFalse(isError(span));
        }
        assertEquals((long) OPS.size(), zabbix("db.client.calls[]"));
        assertEquals(1L, zabbix("db.client.calls[infinispan,,get,orders]"));
        assertEquals(2L, zabbix("db.client.calls[infinispan,,replace,orders]"));
        assertNoKeysOrValues();
        assertNoSpyErrors();
    }

    @Test
    public void aDelegatingCacheAndANearCacheGiveOneSpanPerCall() {
        sync(Arrays.asList("get", "put", "replaceIfSame", "compute"), opts("wrap", "delegating"));
        sync(singletonList("get"), opts("wrap", "near"));

        assertEquals(describe(out), 5, spans().size());
        assertEquals(5L, zabbix("db.client.calls[]"));
        assertEquals("orders", attr(spans().get(0), "db.collection.name"));
    }

    @Test
    public void aFailedResponseReachesTheCallerAndMarksTheSpanAndTheMetric() {
        IllegalStateException error = new IllegalStateException("server s3cret-key");

        List<Object> ret = sync(singletonList("put"), opts("failure", error));

        assertSame(error, ret.get(0));
        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.errors[infinispan]"));
        assertNoSpyErrors();
    }

    @Test
    public void mergeWhichTheClientDoesNotSupportIsAnErrorSpan() {
        List<Object> ret = sync(singletonList("merge"), opts());

        assertTrue(String.valueOf(ret), ret.get(0) instanceof UnsupportedOperationException);
        assertEquals("java.lang.UnsupportedOperationException", attr(only(), "error.type"));
    }
}
