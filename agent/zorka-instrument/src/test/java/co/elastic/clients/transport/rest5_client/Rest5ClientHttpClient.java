package co.elastic.clients.transport.rest5_client;

import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.http.TransportHttpClient;
import co.elastic.clients.transport.rest5_client.low_level.ResponseListener;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub under the Java client's name: hands the request to the low-level client on the caller's thread. */
public class Rest5ClientHttpClient implements TransportHttpClient {
    private final Rest5Client restClient;

    public Rest5ClientHttpClient(Rest5Client restClient) {
        this.restClient = restClient;
    }

    @Override
    public TransportHttpClient.Response performRequest(String endpointId, Object node,
            TransportHttpClient.Request request, TransportOptions options) throws IOException {
        co.elastic.clients.transport.rest5_client.low_level.Response response = restClient.performRequest(new co.elastic.clients.transport.rest5_client.low_level.Request(request.method, request.path));
        return new TransportHttpClient.Response(response.status(), response.body);
    }

    @Override
    public CompletableFuture<TransportHttpClient.Response> performRequestAsync(String endpointId, Object node,
            TransportHttpClient.Request request, TransportOptions options) {
        final CompletableFuture<TransportHttpClient.Response> ret =
            new CompletableFuture<TransportHttpClient.Response>();
        restClient.performRequestAsync(new co.elastic.clients.transport.rest5_client.low_level.Request(request.method, request.path), new ResponseListener() {
            @Override
            public void onSuccess(co.elastic.clients.transport.rest5_client.low_level.Response response) {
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
