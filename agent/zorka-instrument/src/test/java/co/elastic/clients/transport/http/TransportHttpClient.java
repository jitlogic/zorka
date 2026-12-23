package co.elastic.clients.transport.http;

import co.elastic.clients.transport.TransportOptions;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub under the Java client's name. */
public interface TransportHttpClient {
    Response performRequest(String endpointId, Object node, Request request, TransportOptions options)
        throws IOException;

    CompletableFuture<Response> performRequestAsync(String endpointId, Object node, Request request,
                                                    TransportOptions options);

    final class Request {
        public final String method;
        public final String path;

        public Request(String method, String path) {
            this.method = method;
            this.path = path;
        }
    }

    final class Response {
        public final int status;
        public final Object body;

        public Response(int status, Object body) {
            this.status = status;
            this.body = body;
        }
    }
}
