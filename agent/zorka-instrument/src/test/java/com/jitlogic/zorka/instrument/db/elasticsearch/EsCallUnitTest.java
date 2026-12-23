package com.jitlogic.zorka.instrument.db.elasticsearch;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.transport.TransportException;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** Reading the clients' objects, on fakes of both low-level clients. */
public class EsCallUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);

    @After
    public void noWarnings() {
        assertEquals("a missing member was looked up loudly", new ArrayList<String>(), warnings);
    }

    private static co.elastic.clients.transport.Endpoint endpoint(final String id) {
        return new co.elastic.clients.transport.Endpoint() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String method(Object request) {
                return "GET";
            }

            @Override
            public String requestUrl(Object request) {
                return "/";
            }
        };
    }

    @Test
    public void theOperationIsTheEndpointIdWithoutItsPrefix() {
        assertEquals("search", EsCall.operation(dyn, endpoint("es/search")));
        assertEquals("indices.refresh", EsCall.operation(dyn, endpoint("es/indices.refresh")));
        assertEquals("custom", EsCall.operation(dyn, endpoint("custom")));
        assertNull(EsCall.operation(dyn, "es/search"));
        assertNull(EsCall.operation(dyn, null));
    }

    @Test
    public void theCollectionIsTheFirstPathSegmentUnlessItStartsWithAnUnderscore() {
        assertEquals("my-index", EsCall.collection("/my-index/_doc/1"));
        assertEquals("my-index", EsCall.collection("my-index"));
        assertEquals("a,b", EsCall.collection("/a,b/_search"));
        assertEquals("idx", EsCall.collection("/idx?secret=1"));
        assertNull(EsCall.collection("/_bulk"));
        assertNull(EsCall.collection("/_cat/indices/secret"));
        assertNull(EsCall.collection("/"));
        assertNull(EsCall.collection(""));
        assertNull(EsCall.collection(null));
    }

    @Test
    public void theRequestGivesMethodAndCollectionOfBothClients() {
        for (Object request : new Object[] {
                new org.elasticsearch.client.Request("PUT", "/idx/_doc/secret"),
                new co.elastic.clients.transport.rest5_client.low_level.Request("PUT", "/idx/_doc/secret")}) {
            EsCall call = new EsCall();
            call.request(dyn, request);
            assertEquals("PUT", call.method);
            assertEquals("idx", call.collection);
        }
    }

    @Test
    public void theResponseGivesStatusServerAndClusterNameOfBothClients() {
        for (Object response : new Object[] {
                new org.elasticsearch.client.Response(201, "blue", null),
                new co.elastic.clients.transport.rest5_client.low_level.Response(201, "blue", null)}) {
            EsCall call = new EsCall();
            call.response(dyn, response);
            assertEquals(Integer.valueOf(201), call.status);
            assertEquals("svc", call.serverAddress);
            assertEquals(Integer.valueOf(8080), call.serverPort);
            assertEquals("blue", call.namespace);
        }
    }

    @Test
    public void anObjectThatIsNoResponseGivesNothing() {
        EsCall call = new EsCall();
        call.response(dyn, "nothing");
        call.response(dyn, null);
        call.request(dyn, "nothing");
        assertNull(call.status);
        assertNull(call.serverAddress);
        assertNull(call.namespace);
        assertNull(call.method);
    }

    @Test
    public void aBulkHasABatchSizeFromTwoOperationsUp() {
        assertEquals(Integer.valueOf(20), EsCall.batchSize(dyn, new BulkRequest(20)));
        assertNull(EsCall.batchSize(dyn, new BulkRequest(1)));
        assertNull(EsCall.batchSize(dyn, new Object()));
        assertNull(EsCall.batchSize(dyn, null));
    }

    @Test
    public void failedItemsAreTheItemsWithAnError() {
        assertEquals(Integer.valueOf(5), EsCall.failedItems(dyn, new BulkResponse(20, 5)));
        assertNull(EsCall.failedItems(dyn, new BulkResponse(20, 0)));
        assertNull(EsCall.failedItems(dyn, new Object()));
        assertNull(EsCall.failedItems(dyn, null));
    }

    @Test
    public void anExceptionCarriesTheStatusOfItsResponseOrItsOwn() {
        Exception low8 = new org.elasticsearch.client.ResponseException(
            new org.elasticsearch.client.Response(404, "blue", null), "/idx/_doc/1");
        Exception low9 = new co.elastic.clients.transport.rest5_client.low_level.ResponseException(
            new co.elastic.clients.transport.rest5_client.low_level.Response(409, null, null), "/idx/_doc/1");
        for (Exception e : new Exception[] {low8, low9}) {
            EsCall call = new EsCall();
            call.response(dyn, EsCall.responseOf(dyn, e));
            assertNotNull(e.toString(), call.status);
            assertEquals("svc", call.serverAddress);
        }
        assertEquals(Integer.valueOf(404), EsCall.statusOf(dyn, low8));
        assertEquals(Integer.valueOf(409), EsCall.statusOf(dyn, low9));
        assertEquals(Integer.valueOf(400), EsCall.statusOf(dyn, new ElasticsearchException("es/search", 400)));
        assertEquals(Integer.valueOf(503), EsCall.statusOf(dyn, new TransportException(503, "x")));
        assertNull(EsCall.statusOf(dyn, new IOException("refused")));
        assertNull(EsCall.responseOf(dyn, new IOException("refused")));
    }

    @Test
    public void theErrorTypeIsAStatusFrom400UpElseTheExceptionClass() {
        assertEquals("404", EsCall.errorType(404, null));
        assertEquals("503", EsCall.errorType(503, new IOException()));
        assertEquals("java.io.IOException", EsCall.errorType(null, new IOException()));
        assertEquals("java.io.IOException", EsCall.errorType(200, new IOException()));
        assertNull(EsCall.errorType(200, null));
        assertNull(EsCall.errorType(null, null));
    }

    @Test
    public void onlyExceptionsOfTheClientsHideTheirMessages() {
        assertTrue(EsCall.isClientException(new ElasticsearchException("es/search", 400)));
        assertTrue(EsCall.isClientException(new TransportException(500, "x")));
        assertTrue(EsCall.isClientException(new org.elasticsearch.client.ResponseException(
            new org.elasticsearch.client.Response(404, null, null), "/idx/_doc/1")));
        assertFalse(EsCall.isClientException(new IOException()));
    }
}
