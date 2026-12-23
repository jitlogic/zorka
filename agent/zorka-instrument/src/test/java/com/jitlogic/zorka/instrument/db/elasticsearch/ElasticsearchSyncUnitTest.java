package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.Assert.*;

/** Sync calls of the Java client and of the low-level clients: one {@code db} Span and one record each. */
public class ElasticsearchSyncUnitTest extends ElasticsearchTestBase {

    private static final String PATH = "/idx/_doc/secret-id";

    private static final Object BODY = "answer";

    private void answer(int status) {
        Wire.answer.status = status;
        Wire.answer.cluster = "blue";
        Wire.answer.body = BODY;
    }

    private Map<String, Object> onlyAttrs() {
        return attrs(onlySpan());
    }

    private void clean() {
        assertNull("the thread's slot is left behind", slot());
        assertNothingSecret();
        assertNoSpyErrors();
    }

    @Test
    public void aCallOfEveryClientShapeIsOneDbSpanWithTheEndpointIdAndOneRecord() {
        start();
        answer(200);
        for (String client : CLIENTS) {
            out.clear();
            assertSame(BODY, call("sync", client, "es/search", "POST", "/idx/_search"));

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
            assertNull(attrs.get("db.operation.batch.size"));
            assertNull(attrs.get("elasticsearch.bulk.failed_items"));
            assertFalse(isError(span));
        }
        assertEquals(3L, zabbix("db.client.calls[]"));
        assertEquals(3L, zabbix("db.client.calls[elasticsearch,blue,search,idx,svc]"));
        assertEquals(0L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void aCallOfTheLowLevelClientAloneIsOneSpanNamedByTheHttpMethod() {
        start();
        answer(201);
        for (String client : new String[] {"8x", "9x"}) {
            out.clear();
            assertEquals(201, call("raw", client, "PUT", PATH));

            Map<String, Object> attrs = onlyAttrs();
            assertEquals("PUT", attrs.get("db.operation.name"));
            assertEquals("PUT", attrs.get("http.request.method"));
            assertEquals("idx", attrs.get("db.collection.name"));
            assertEquals("201", attrs.get("db.response.status_code"));
            assertEquals("CLIENT", attrs.get("span.kind"));
        }
        assertEquals(2L, zabbix("db.client.calls[elasticsearch,blue,PUT,idx,svc]"));
        assertEquals(2L, zabbix("db.client.calls[]"));
        clean();
    }

    @Test
    public void aBulkCountsItsOperationsAndItsFailedItems() {
        start();
        answer(200);
        Wire.answer.body = call("bulkResponse", 20, 5);
        for (String client : CLIENTS) {
            out.clear();
            call("bulk", client, 20);

            Map<String, Object> attrs = onlyAttrs();
            assertEquals("bulk", attrs.get("db.operation.name"));
            assertEquals(20, attrs.get("db.operation.batch.size"));
            assertEquals(5, attrs.get("elasticsearch.bulk.failed_items"));
            assertNull(attrs.get("db.collection.name"));
            assertFalse(isError(spans().get(0)));
        }
        clean();
    }

    @Test
    public void aStatusFrom400UpReturnedNormallyIsTheErrorType() {
        start();
        answer(404);
        assertSame(BODY, call("sync", "9x", "es/get", "GET", PATH));
        assertEquals(404, call("raw", "8x", "GET", PATH));

        assertEquals(describe(), 2, spans().size());
        for (TraceRecord span : spans()) {
            assertEquals("404", attrs(span).get("error.type"));
            assertEquals("404", attrs(span).get("db.response.status_code"));
            assertTrue(isError(span));
        }
        assertEquals(2L, zabbix("db.client.errors[]"));
        assertEquals(1L, zabbix("db.client.errors[elasticsearch,blue,get]"));
        clean();
    }

    @Test
    public void anElasticsearchExceptionGivesItsStatusAndReachesTheCaller() {
        start();
        answer(400);
        Wire.answer.esError = true;
        for (String client : CLIENTS) {
            out.clear();
            try {
                call("sync", client, "es/search", "POST", "/idx/_search");
                fail();
            } catch (RuntimeException e) {
                assertEquals("co.elastic.clients.elasticsearch._types.ElasticsearchException",
                    e.getClass().getName());
            }
            TraceRecord span = onlySpan();
            assertEquals("400", attrs(span).get("error.type"));
            assertTrue(isError(span));
            assertNotNull("the exception is recorded", span.getException());
        }
        assertEquals(3L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void aResponseExceptionGivesItsStatus() {
        start();
        answer(409);
        Wire.answer.responseException = true;
        for (String client : new String[] {"8x", "9x"}) {
            for (boolean typed : new boolean[] {false, true}) {
                out.clear();
                Throwable e = typed ? thrown("sync", client, "es/index", "PUT", PATH)
                    : thrown("raw", client, "PUT", PATH);
                assertNotNull(e);
                assertTrue(e.getClass().getName(), e.getClass().getName().endsWith("ResponseException"));
                Map<String, Object> attrs = onlyAttrs();
                assertEquals("409", attrs.get("error.type"));
                assertEquals("409", attrs.get("db.response.status_code"));
                assertEquals("svc", attrs.get("server.address"));
            }
        }
        assertEquals(4L, zabbix("db.client.errors[]"));
        clean();
    }

    @Test
    public void anExceptionWithoutAResponseGivesItsClass() {
        start();
        Wire.answer.failure = new IOException("connect to secret-host refused");
        for (String client : new String[] {"8.5", "9x"}) {
            for (boolean typed : new boolean[] {false, true}) {
                out.clear();
                assertSame(Wire.answer.failure, typed ? thrown("sync", client, "es/search", "POST", "/idx/_search")
                    : thrown("raw", client, "GET", PATH));
                Map<String, Object> attrs = onlyAttrs();
                assertEquals("java.io.IOException", attrs.get("error.type"));
                assertNull(attrs.get("db.response.status_code"));
                assertEquals(typed ? "search" : "GET", attrs.get("db.operation.name"));
            }
        }
        assertEquals(4L, zabbix("db.client.errors[]"));
        assertNull(slot());
        assertNoSpyErrors();
    }

    @Test
    public void aFailureBeforeTheLowLevelCallIsStillOneSpanOfTheOperation() {
        start();
        try {
            call("sync", "9x", "es/search", "POST", null);
            fail();
        } catch (NullPointerException e) {
            // the request's path is missing: the fake client fails before the low-level call
        }
        Map<String, Object> attrs = onlyAttrs();
        assertEquals("search", attrs.get("db.operation.name"));
        assertEquals("java.lang.NullPointerException", attrs.get("error.type"));
        clean();
    }
    @Test
    public void theTemplatesOperationIsTheOutermostMethodCalled() {
        start();
        answer(200);
        for (String operation : new String[] {"save", "search", "get"}) {
            out.clear();
            assertEquals(BODY, call("template", "9x", operation));
            assertEquals(operation, attrs(onlySpan()).get("spring.data.operation"));
            assertNull(slot());
        }
        out.clear();
        call("template", "9x", "indexOps");
        call("sync", "9x", "es/search", "POST", "/idx/_search");

        assertEquals(describe(), 2, spans().size());
        for (TraceRecord span : spans()) {
            assertNull(attrs(span).get("spring.data.operation"));
        }
        clean();
    }

    @Test
    public void aTemplateCallThatThrowsLeavesNoOperationBehind() {
        start();
        Wire.answer.failure = new IOException("refused");
        assertNotNull(thrown("template", "8x", "search"));
        assertEquals("search", attrs(onlySpan()).get("spring.data.operation"));
        clean();
    }
    @Test
    public void theGroupSwitchedOffRegistersNoProbe() {
        start(new String[] {"db/elasticsearch"}, "elasticsearch.instrument", "no");
        answer(200);
        assertEquals(BODY, call("sync", "9x", "es/search", "POST", "/idx/_search"));

        assertNull(f.sdefs().get("ES_OP"));
        assertNull(f.sdefs().get("ES_LL"));
        assertEquals(describe(), 0, spans().size());
    }
}
