package reactor.netty.http.client;

import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.SocketAddress;
import java.util.Collections;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * Test stub under Reactor Netty's name: {@code MonoHttpConnect.subscribe} makes one {@code HttpClientHandler} on the
 * subscribing thread; {@code requestWithBody} runs per attempt (replacing the request headers, then calling the
 * {@code send} function) and returns the lazy send; {@code test} is the retry filter (redirects, one retried reset).
 */
final class HttpClientConnect {

    private HttpClientConnect() {
    }

    static final class MonoHttpConnect extends Mono<Object> {

        final HttpClientConfig config;
        volatile HttpClientHandler handler;
        volatile CoreSubscriber<? super Object> actual;

        MonoHttpConnect(HttpClientConfig config) {
            this.config = config;
        }

        @Override
        public void subscribe(CoreSubscriber<? super Object> actual) {
            HttpClientHandler handler = new HttpClientHandler(config);
            this.handler = handler;
            this.actual = actual;
        }

        /** The connection failed (or the response was a redirect): retried when the handler's filter passes it. */
        boolean fail(Throwable t) {
            if (handler.test(t)) {
                return true;
            }
            if (actual != null) {
                actual.onError(t);
            }
            return false;
        }
    }

    static final class HttpClientHandler extends SocketAddress implements Predicate<Throwable> {

        volatile HttpMethod method;
        final BiFunction<? super HttpClientRequest, Object, ? extends Mono<Void>> handler;
        volatile UriEndpoint toURI;
        volatile boolean shouldRetry;
        final HttpHeaders defaultHeaders = new HttpHeaders(Collections.singletonMap("user-agent", "ReactorNetty"));

        HttpClientHandler(HttpClientConfig config) {
            this.method = config.method;
            this.handler = config.body;
            this.toURI = new UriEndpoint(config.uri);
            this.shouldRetry = true;
        }

        Mono<Void> requestWithBody(final HttpClientOperations ops) {
            ops.requestHeaders().set(defaultHeaders);
            ops.requestHeaders().set("host", toURI.host);
            final Mono<Void> body = handler != null ? handler.apply(ops, ops) : null;
            return new Mono<Void>() {
                @Override
                public void subscribe(CoreSubscriber<? super Void> actual) {
                    block();
                }

                @Override
                public Void block() {
                    if (body != null) {
                        body.block();
                    }
                    ops.send();
                    return null;
                }
            };
        }

        @Override
        public boolean test(Throwable t) {
            if (t instanceof RedirectClientException) {
                toURI = new UriEndpoint(((RedirectClientException) t).location);
                return true;
            }
            if (shouldRetry && t instanceof IOException && "Connection reset".equals(t.getMessage())) {
                shouldRetry = false;
                return true;
            }
            return false;
        }
    }
}
