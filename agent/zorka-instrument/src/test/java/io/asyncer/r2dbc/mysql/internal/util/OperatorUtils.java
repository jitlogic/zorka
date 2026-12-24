package io.asyncer.r2dbc.mysql.internal.util;

import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

/** Fake of the driver's operators. */
public final class OperatorUtils {

    private OperatorUtils() {
    }

    public static <T> Flux<T> discardOnCancel(Flux<T> source) {
        return new Flux<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                source.subscribe(new DiscardOnCancelSubscriber<T>(actual));
            }
        };
    }
}
