package org.springframework.web.reactive.function.client;

/** Test stub under Spring's name. */
public interface ExchangeStrategies {

    static ExchangeStrategies withDefaults() {
        return new ExchangeStrategies() {
        };
    }
}
