package co.elastic.clients.transport.rest_client;

import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.http.TransportHttpClient;
import org.elasticsearch.client.ResponseListener;
import org.elasticsearch.client.RestClient;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub under the Java client's name: hands the request to the low-level client on the caller's thread. */
public class RestClientHttpClient implements TransportHttpClient {
    private final RestClient restClient;

    public RestClientHttpClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public TransportHttpClient.Response performRequest(String endpointId, Object node,
            TransportHttpClient.Request request, TransportOptions options) throws IOException {
        org.elasticsearch.client.Response response = restClient.performRequest(new org.elasticsearch.client.Request(request.method, request.path));
        return new TransportHttpClient.Response(response.status(), response.body);
    }

    @Override
    public CompletableFuture<TransportHttpClient.Response> performRequestAsync(String endpointId, Object node,
            TransportHttpClient.Request request, TransportOptions options) {
        final CompletableFuture<TransportHttpClient.Response> ret =
            new CompletableFuture<TransportHttpClient.Response>();
        restClient.performRequestAsync(new org.elasticsearch.client.Request(request.method, request.path), new ResponseListener() {
            @Override
            public void onSuccess(org.elasticsearch.client.Response response) {
                ret.complete(new TransportHttpClient.Response(response.status(), response.body));
            }

            @Override
            public void onFailure(Exception exception) {
                ret.completeExceptionally(exception);
            }
        });
        return ret;
    }
}
