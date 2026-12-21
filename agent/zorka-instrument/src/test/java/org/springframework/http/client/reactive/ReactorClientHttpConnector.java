package org.springframework.http.client.reactive;

import org.springframework.http.HttpMethod;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.ClientCalls;
import reactor.netty.http.client.HttpClientConfig;

import java.net.URI;
import java.util.function.Function;

/**
 * Test stub under Spring's name: {@code connect} makes Reactor Netty's connect Mono with a {@code send} function that
 * is a lambda of this class (so its class name starts with this one's, as in Spring), which adapts the Reactor Netty
 * request and calls the callback ({@code ClientRequest.writeTo}).
 */
public class ReactorClientHttpConnector implements ClientHttpConnector {

    private volatile Mono<Object> last;

    @Override
    public Mono<Object> connect(HttpMethod method, URI uri, Function<? super ClientHttpRequest, Mono<Void>> callback) {
        HttpClientConfig config = new HttpClientConfig(method.name(), uri.toString(),
            (request, outbound) -> callback.apply(new ReactorClientHttpRequest(method, uri, request)));
        last = ClientCalls.connect(config);
        return last;
    }

    /** @return the connect Mono {@code connect} made last (tests only) */
    public Mono<Object> lastConnect() {
        return last;
    }
}
