package reactor.netty.http.client;

import io.netty.handler.codec.http.HttpMethod;
import reactor.core.publisher.Mono;

import java.util.function.BiFunction;

/** Test stub under Reactor Netty's name: method, URI and the {@code send} function ({@code body}). */
public final class HttpClientConfig {

    final HttpMethod method;
    final String uri;
    final BiFunction<? super HttpClientRequest, Object, ? extends Mono<Void>> body;

    public HttpClientConfig(String method, String uri,
                            BiFunction<? super HttpClientRequest, Object, ? extends Mono<Void>> body) {
        this.method = new HttpMethod(method);
        this.uri = uri;
        this.body = body;
    }
}
