package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@code CB_SEND} and {@code CB_DONE} on key-value requests. */
public class CouchbaseKvUnitTest extends CouchbaseTestBase {

    private static final String CALLS = "db.client.calls[]";

    @Test
    public void aRequestIsOneSpanFromSendToSucceedOnAnIoThread() {
        start();
        Object get = call("kv", "get", "travel");
        call("send", get);
        assertEquals("open until the answer", 0, spans().size());
        assertEquals(0L, zabbix(CALLS));

        call("dispatch", get, "cb1", 11210);
        call("succeed", get, "SUCCESS");

        TraceRecord span = only();
        assertEquals(map("db.system.name", "couchbase", "db.operation.name", "get", "db.namespace", "travel|_default",
            "db.collection.name", "_default", "server.address", "cb1", "server.port", "11210"), attrs(span));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertEquals("com.couchbase.client.core.Core", name(span.getClassId()));
        assertEquals("send", name(span.getMethodId()));
        assertFalse(isError(span));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix("db.client.calls[couchbase,travel|_default,get,_default,cb1]"));
        assertEquals("SUCCESS", call("result", get));
        assertNoSpyErrors();
    }

    @Test
    public void everyUserOperationOfTheListIsASpan() {
        start();
        String[] ops = {"get", "get_or_null", "get_and_lock", "get_and_touch", "exists", "get_replica", "lookup_in",
            "lookup_in_replica", "mutate_in", "insert", "upsert", "replace", "remove", "touch", "unlock", "append",
            "prepend", "increment", "decrement"};
        for (int i = 0; i < ops.length; i++) {
            exchange(call("kv", ops[i], "travel"), "SUCCESS");
            assertEquals(ops[i], i + 1, spans().size());
            assertEquals(ops[i], attr(spans().get(i), "db.operation.name"));
        }
    }

    @Test
    public void requestsOfTheSdkItselfAreNoSpans() {
        start();
        for (String op : new String[]{"carrier_bucket_config", "carrier_global_config", "get_collection_id",
            "get_collection_manifest", "noop", "ping", "observe_via_cas", "range_scan_create"}) {
            exchange(call("internal", op), "SUCCESS");
        }
        assertEquals(0, spans().size());
        assertEquals(0L, zabbix(CALLS));
        assertNoSpyErrors();
    }

    @Test
    public void aRetryAndASecondCompletionAddNothing() {
        start();
        Object upsert = call("kv", "upsert", "travel");
        call("send", upsert);
        call("resend", upsert);
        call("succeed", upsert, "SUCCESS");
        call("cancel", upsert, "TIMEOUT");
        call("fail", upsert, call("failure"));

        assertFalse(isError(only()));
        assertNull(attr(only(), "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix("db.client.errors[]"));
    }

    @Test
    public void anotherStatusIsAnAttributeAndNoError() {
        start();
        exchange(call("kv", "get", "travel"), "NOT_FOUND");
        exchange(call("kv", "insert", "travel"), "EXISTS");

        assertEquals("NOT_FOUND", attr(spans().get(0), "db.response.status_code"));
        assertEquals("EXISTS", attr(spans().get(1), "db.response.status_code"));
        for (TraceRecord span : spans()) {
            assertFalse(isError(span));
            assertNull(attr(span, "error.type"));
        }
        assertEquals(0L, zabbix("db.client.errors[]"));
    }

    @Test
    public void aFailureIsAnErrorWithTheClassNameAndWithoutTheMessage() {
        start();
        Object get = call("kv", "get", "travel");
        Object error = call("failure");
        call("send", get);
        call("fail", get, error);

        TraceRecord span = only();
        assertTrue(isError(span));
        assertEquals("com.couchbase.client.core.error.CouchbaseException", attr(span, "error.type"));
        assertNotNull(span.getException());
        assertNull("not dispatched", attr(span, "server.address"));
        assertTrue(((Throwable) error).getMessage().contains(KEY));
        assertNowhere(KEY);
        assertEquals(1L, zabbix("db.client.errors[]"));
        assertSame(error, call("result", get));
    }

    @Test
    public void aWrapperOfAnSdkExceptionLosesItsMessageAndOthersKeepTheirs() {
        start();
        Object get = call("kv", "get", "travel");
        call("send", get);
        call("fail", get, new IllegalStateException("translated " + KEY, (Throwable) call("failure")));
        assertNowhere(KEY);

        Object other = call("kv", "get", "travel");
        call("send", other);
        call("fail", other, new IllegalStateException("encoder failed"));
        assertEquals("encoder failed", ((SymbolicException) spans().get(1).getException()).getMessage());
    }

    @Test
    public void aCancellationIsATimeoutOrCancelled() {
        start();
        for (String reason : new String[]{"TIMEOUT", "SHUTDOWN"}) {
            Object get = call("kv", "get", "travel");
            call("send", get);
            call("cancel", get, reason);
        }
        assertEquals("timeout", attr(spans().get(0), "error.type"));
        assertEquals("cancelled", attr(spans().get(1), "error.type"));
        assertTrue(isError(spans().get(0)));
        assertTrue(isError(spans().get(1)));
        assertEquals(2L, zabbix("db.client.errors[]"));
    }

    @Test
    public void aRequestFailedInsideSendEndsItsSpan() {
        start();
        call("sendFailing", call("kv", "get", "travel"), call("failure"));
        assertTrue(isError(only()));
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void namespaceAndCollectionAreThoseOfTheRequest() {
        start();
        exchange(call("kv", "get", "travel", "inventory", "hotel"), "SUCCESS");
        exchange(call("kv", "get", "travel", null, null), "SUCCESS");

        assertEquals("travel|inventory", attr(spans().get(0), "db.namespace"));
        assertEquals("hotel", attr(spans().get(0), "db.collection.name"));
        assertEquals("travel", attr(spans().get(1), "db.namespace"));
        assertNull(attr(spans().get(1), "db.collection.name"));
    }

    @Test
    public void withTheGroupOffNothingIsRegistered() {
        start("couchbase.instrument", "no");
        assertTrue(f.sdefs().keySet().toString(), f.sdefs().keySet().stream().noneMatch(n -> n.startsWith("CB_")));
        exchange(call("kv", "get", "travel"), "SUCCESS");
        assertEquals(0, spans().size());
    }

    @Test
    public void withoutTheTracerNothingIsRegistered() {
        start("tracer", "no");
        assertTrue(f.sdefs().keySet().toString(), f.sdefs().keySet().stream().noneMatch(n -> n.startsWith("CB_")));
    }
}
