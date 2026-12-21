package org.springframework.web.reactive.function.client;

import org.springframework.http.client.reactive.ClientHttpConnector;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

/**
 * Test stub under Spring's name: {@code DefaultExchangeFunction.exchange} connects through the connector with
 * {@code writeTo} as the request callback; an error of the connect Mono goes through the private
 * {@code wrapException}, as in Spring.
 */
public abstract class ExchangeFunctions {

    public static ExchangeFunction create(ClientHttpConnector connector) {
        return new DefaultExchangeFunction(connector, ExchangeStrategies.withDefaults());
    }

    private static class DefaultExchangeFunction implements ExchangeFunction {

        private final ClientHttpConnector connector;
        private final ExchangeStrategies strategies;

        DefaultExchangeFunction(ClientHttpConnector connector, ExchangeStrategies strategies) {
            this.connector = connector;
            this.strategies = strategies;
        }

        @Override
        public Mono<Object> exchange(final ClientRequest clientRequest) {
            final Mono<Object> connect = connector.connect(clientRequest.method(), clientRequest.url(),
                r -> clientRequest.writeTo(r, strategies));
            return new Mono<Object>() {
                @Override
                public void subscribe(final CoreSubscriber<? super Object> actual) {
                    connect.subscribe(new CoreSubscriber<Object>() {
                        @Override
                        public void onSubscribe(org.reactivestreams.Subscription s) {
                            actual.onSubscribe(s);
                        }

                        @Override
                        public void onNext(Object o) {
                            actual.onNext(o);
                        }

                        @Override
                        public void onError(Throwable t) {
                            wrapException(t, clientRequest).subscribe(actual);
                        }

                        @Override
                        public void onComplete() {
                            actual.onComplete();
                        }
                    });
                }
            };
        }

        private Mono<Object> wrapException(final Throwable t, ClientRequest request) {
            return new Mono<Object>() {
                @Override
                public void subscribe(CoreSubscriber<? super Object> actual) {
                    actual.onError(new IllegalStateException("WebClientRequestException", t));
                }
            };
        }
    }
}
