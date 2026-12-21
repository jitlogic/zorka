package reactor.kafka.receiver;

import reactor.core.publisher.Mono;

/** Fake of reactor-kafka's {@code ReceiverOffset}. */
public interface ReceiverOffset {

    long offset();

    void acknowledge();

    Mono<Void> commit();
}
