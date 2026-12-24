package org.mariadb.r2dbc;

import com.example.r2dbcapp.R2dbcScenarios;
import org.mariadb.r2dbc.message.ServerMessage;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** As {@code Flux.defer}: the requests are sent when the results are subscribed to, one result for each. */
final class Results extends Flux<MariadbResult> {
    private final List<Supplier<Flux<ServerMessage>>> requests = new ArrayList<Supplier<Flux<ServerMessage>>>();

    Results(List<Supplier<Flux<ServerMessage>>> requests) {
        this.requests.addAll(requests);
    }

    @Override
    public void subscribe(CoreSubscriber<? super MariadbResult> actual) {
        actual.onSubscribe(new Subscription() {
            @Override
            public void request(long n) {
            }

            @Override
            public void cancel() {
            }
        });
        for (Supplier<Flux<ServerMessage>> request : requests) {
            actual.onNext(R2dbcScenarios.made(new MariadbResult(request.get())));
        }
        actual.onComplete();
    }
}
