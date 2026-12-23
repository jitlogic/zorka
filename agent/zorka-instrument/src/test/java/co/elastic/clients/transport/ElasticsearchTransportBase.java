package co.elastic.clients.transport;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.transport.http.TransportHttpClient;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub under the name of the 8.10+ and 9.x base transport. */
public class ElasticsearchTransportBase implements ElasticsearchTransport {
    private final TransportHttpClient httpClient;

    public ElasticsearchTransportBase(TransportHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public final Object performRequest(Object request, Endpoint endpoint, TransportOptions options)
            throws IOException {
        java.util.Objects.requireNonNull(endpoint.requestUrl(request));
        return decode(endpoint, httpClient.performRequest(endpoint.id(), null,
            new TransportHttpClient.Request(endpoint.method(request), endpoint.requestUrl(request)), options));
    }

    @Override
    public final CompletableFuture<Object> performRequestAsync(Object request, Endpoint endpoint,
                                                               TransportOptions options) {
        CompletableFuture<Object> ret = new CompletableFuture<Object>();
        httpClient.performRequestAsync(endpoint.id(), null,
            new TransportHttpClient.Request(endpoint.method(request), endpoint.requestUrl(request)), options)
            .whenComplete((response, failure) -> {
                if (failure != null) {
                    ret.completeExceptionally(failure);
                    return;
                }
                try {
                    ret.complete(decode(endpoint, response));
                } catch (RuntimeException e) {
                    ret.completeExceptionally(e);
                }
            });
        return ret;
    }

    private static Object decode(Endpoint endpoint, TransportHttpClient.Response response) {
        if (response.status >= 400 && com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire.answer.esError) {
            throw new ElasticsearchException(endpoint.id(), response.status);
        }
        return response.body;
    }
}
