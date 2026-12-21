package reactor.kafka.receiver.internals;

import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;
import reactor.kafka.receiver.ReceiverOffset;

import java.util.concurrent.atomic.AtomicBoolean;

/** Fake of reactor-kafka's package-private {@code ConsumerHandler}: it only builds the offsets. */
class ConsumerHandler {

    /** The offset reactor-kafka hands out: {@code acknowledge} is idempotent, {@code commit} only builds a Mono. */
    static class CommittableOffset implements ReceiverOffset {

        private final long offset;
        private final AtomicBoolean acknowledged = new AtomicBoolean();

        CommittableOffset(long offset) {
            this.offset = offset;
        }

        @Override
        public long offset() {
            return offset;
        }

        @Override
        public void acknowledge() {
            acknowledged.set(true);
        }

        @Override
        public Mono<Void> commit() {
            return new Mono<Void>() {
                @Override
                public void subscribe(CoreSubscriber<? super Void> actual) {
                    // never subscribed by the Probes
                }
            };
        }
    }
}
