package co.elastic.clients.fixture;

import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.transport.ElasticsearchTransportBase;
import co.elastic.clients.transport.Endpoint;
import co.elastic.clients.transport.Transport;
import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.http.TransportHttpClient;
import co.elastic.clients.transport.rest5_client.Rest5ClientHttpClient;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import co.elastic.clients.transport.rest_client.RestClientHttpClient;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.elasticsearch.client.RestClient;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/**
 * The application of the tests, loaded with the fakes. A client is {@code 8.5} (the transport implements the interface
 * itself), {@code 8x} (base transport, rest-client) or {@code 9x} (base transport, rest5-client).
 */
public final class EsFixture {

    private EsFixture() {
    }

    public static Transport transport(String client) {
        if ("8.5".equals(client)) {
            return new RestClientTransport(new RestClient());
        }
        if ("8x".equals(client)) {
            return new ElasticsearchTransportBase(new RestClientHttpClient(new RestClient()));
        }
        return new ElasticsearchTransportBase(new Rest5ClientHttpClient(new Rest5Client()));
    }

    private static Endpoint endpoint(final String id, final String method, final String path) {
        return new Endpoint() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String method(Object request) {
                return method;
            }

            @Override
            public String requestUrl(Object request) {
                return path;
            }
        };
    }

    public static Object typed(Transport transport, String id, String method, String path, Object request) {
        try {
            return transport.performRequest(request, endpoint(id, method, path), null);
        } catch (IOException e) {
            throw sneaky(e);
        }
    }

    /** {@code ElasticsearchClient}: one call. */
    public static Object sync(String client, String id, String method, String path) {
        return typed(transport(client), id, method, path, new Object());
    }

    /** {@code ElasticsearchAsyncClient}: one call. */
    public static CompletableFuture<Object> async(String client, String id, String method, String path) {
        return transport(client).performRequestAsync(new Object(), endpoint(id, method, path), null);
    }

    /**
     * The Java client's {@code RetryConfig} shape: the sync call waits for the low-level client's async one, answered
     * on the I/O thread.
     */
    public static Object retryingSync(final String client, String id, String method, String path) {
        TransportHttpClient http = "9x".equals(client) ? new Rest5ClientHttpClient(new Rest5Client())
            : new RestClientHttpClient(new RestClient());
        return typed(new ElasticsearchTransportBase(new TransportHttpClient() {
            @Override
            public Response performRequest(String endpointId, Object node, Request request, TransportOptions options) {
                CompletableFuture<Response> pending = http.performRequestAsync(endpointId, node, request, options);
                Wire.complete();
                return pending.join();
            }

            @Override
            public CompletableFuture<Response> performRequestAsync(String endpointId, Object node, Request request,
                                                                   TransportOptions options) {
                return http.performRequestAsync(endpointId, node, request, options);
            }
        }), id, method, path, new Object());
    }

    /** A bulk of {@code size} operations; the server's answer is the given {@code BulkResponse} body. */
    public static Object bulk(String client, Integer size) {
        return typed(transport(client), "es/bulk", "POST", "/_bulk", new BulkRequest(size));
    }

    public static CompletableFuture<Object> bulkAsync(String client, Integer size) {
        return transport(client).performRequestAsync(new BulkRequest(size), endpoint("es/bulk", "POST", "/_bulk"),
            null);
    }

    /** A bulk response of {@code size} items of which {@code failed} have an error. */
    public static Object bulkResponse(Integer size, Integer failed) {
        return new BulkResponse(size, failed);
    }

    /** The application's own low-level call; returns the status. */
    public static Object raw(String client, String method, String path) {
        try {
            if ("9x".equals(client)) {
                return new Rest5Client().performRequest(
                    new co.elastic.clients.transport.rest5_client.low_level.Request(method, path)).status();
            }
            return new RestClient().performRequest(new org.elasticsearch.client.Request(method, path)).status();
        } catch (IOException e) {
            throw sneaky(e);
        }
    }

    /** The application's own async low-level call with its own listener. */
    public static void rawAsync(String client, String method, String path, Runnable done) {
        if ("9x".equals(client)) {
            new Rest5Client().performRequestAsync(
                new co.elastic.clients.transport.rest5_client.low_level.Request(method, path), new Listener5(done));
        } else {
            new RestClient().performRequestAsync(new org.elasticsearch.client.Request(method, path),
                new Listener(done));
        }
    }

    /** The application's own request through the Apache async client, outside any Elasticsearch client. */
    public static void apache(String client, String method, String uri) {
        if ("9x".equals(client)) {
            new org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient().execute(method, uri);
        } else {
            new org.apache.http.impl.nio.client.CloseableHttpAsyncClient().execute(method, uri);
        }
    }

    public static Object template(String client, String operation) {
        ElasticsearchTemplate t = new ElasticsearchTemplate(transport(client));
        switch (operation) {
            case "save":
                return t.save(new Object());
            case "search":
                return t.search(new Object());
            case "get":
                return t.get("secret-id");
            default:
                return t.indexOps("idx");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneaky(Throwable t) throws T {
        throw (T) t;
    }

    private static final class Listener implements org.elasticsearch.client.ResponseListener {
        private final Runnable done;

        Listener(Runnable done) {
            this.done = done;
        }

        @Override
        public void onSuccess(org.elasticsearch.client.Response response) {
            done.run();
        }

        @Override
        public void onFailure(Exception exception) {
            done.run();
        }
    }

    private static final class Listener5
            implements co.elastic.clients.transport.rest5_client.low_level.ResponseListener {
        private final Runnable done;

        Listener5(Runnable done) {
            this.done = done;
        }

        @Override
        public void onSuccess(co.elastic.clients.transport.rest5_client.low_level.Response response) {
            done.run();
        }

        @Override
        public void onFailure(Exception exception) {
            done.run();
        }
    }
}
