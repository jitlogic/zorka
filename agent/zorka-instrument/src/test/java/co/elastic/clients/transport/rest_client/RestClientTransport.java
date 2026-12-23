package co.elastic.clients.transport.rest_client;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.Endpoint;
import co.elastic.clients.transport.TransportOptions;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseListener;
import org.elasticsearch.client.RestClient;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub of the 8.5 shape: implements the transport itself, over the low-level client. */
public class RestClientTransport implements ElasticsearchTransport {
    private final RestClient restClient;

    public RestClientTransport(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Object performRequest(Object request, Endpoint endpoint, TransportOptions options) throws IOException {
        return decode(endpoint, restClient.performRequest(low(request, endpoint)));
    }

    @Override
    public CompletableFuture<Object> performRequestAsync(Object request, Endpoint endpoint,
                                                         TransportOptions options) {
        final CompletableFuture<Object> ret = new CompletableFuture<Object>();
        restClient.performRequestAsync(low(request, endpoint), new ResponseListener() {
            @Override
            public void onSuccess(Response response) {
                try {
                    ret.complete(decode(endpoint, response));
                } catch (RuntimeException e) {
                    ret.completeExceptionally(e);
                }
            }

            @Override
            public void onFailure(Exception exception) {
                ret.completeExceptionally(exception);
            }
        });
        return ret;
    }

    private static Request low(Object request, Endpoint endpoint) {
        return new Request(endpoint.method(request), endpoint.requestUrl(request));
    }

    private static Object decode(Endpoint endpoint, Response response) {
        if (response.status() >= 400 && Wire.answer.esError) {
            throw new ElasticsearchException(endpoint.id(), response.status());
        }
        return response.body;
    }
}
