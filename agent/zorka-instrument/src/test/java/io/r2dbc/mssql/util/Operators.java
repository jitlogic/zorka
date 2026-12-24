package io.r2dbc.mssql.util;

import reactor.core.publisher.Flux;

/** Fake of the driver's operators. */
public final class Operators {

    private Operators() {
    }

    public static <T> Flux<T> discardOnCancel(Flux<T> source) {
        return new FluxDiscardOnCancel<T>(source, () -> { });
    }
}
