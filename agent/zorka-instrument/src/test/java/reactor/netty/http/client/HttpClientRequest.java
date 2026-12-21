package reactor.netty.http.client;

import io.netty.handler.codec.http.HttpHeaders;

/** Test stub under Reactor Netty's name: the request a {@code send} function sees. */
public interface HttpClientRequest {

    HttpHeaders requestHeaders();
}
