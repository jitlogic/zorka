package io.r2dbc.mssql;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.mssql.message.Message;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.function.Supplier;

/** As {@code Flux.defer}: the exchanges are assembled when the results are subscribed to, one for each. */
final class Results extends Flux<MssqlResult> {
    private final List<Supplier<Flux<Message>>> exchanges;

    Results(List<Supplier<Flux<Message>>> exchanges) {
        this.exchanges = exchanges;
    }

    @Override
    public void subscribe(CoreSubscriber<? super MssqlResult> actual) {
        actual.onSubscribe(new Subscription() {
            @Override
            public void request(long n) {
            }

            @Override
            public void cancel() {
            }
        });
        for (Supplier<Flux<Message>> exchange : exchanges) {
            actual.onNext(R2dbcScenarios.made(new MssqlResult(exchange.get())));
        }
        actual.onComplete();
    }
}
