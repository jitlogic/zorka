package io.r2dbc.postgresql.util;

import reactor.core.publisher.Flux;

/** Fake of the driver's operators. */
public final class Operators {

    private Operators() {
    }

    public static <T> Flux<T> discardOnCancel(Flux<T> source) {
        return new FluxDiscardOnCancel<T>(source, () -> { });
    }

    public static <T> Flux<T> discardOnCancel(Flux<T> source, Runnable cancelConsumer) {
        return new FluxDiscardOnCancel<T>(source, cancelConsumer);
    }
}
