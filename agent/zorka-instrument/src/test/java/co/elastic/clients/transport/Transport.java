package co.elastic.clients.transport;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Test stub under the Java client's name (the generics of the library erased). */
public interface Transport {
    Object performRequest(Object request, Endpoint endpoint, TransportOptions options) throws IOException;

    CompletableFuture<Object> performRequestAsync(Object request, Endpoint endpoint, TransportOptions options);
}
