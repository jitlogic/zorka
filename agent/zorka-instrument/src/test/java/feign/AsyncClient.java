package feign;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Test stub named as OpenFeign's async client interface; {@code feign.http2client.Http2Client} implements both. */
public interface AsyncClient<C> {
    CompletableFuture<Response> execute(Request request, Request.Options options, Optional<C> requestContext);
}
