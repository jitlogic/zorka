package reactor.kafka.receiver.internals;

import reactor.kafka.receiver.ReceiverOffset;

/** Public door to the package-private {@code ConsumerHandler$CommittableOffset} of the fakes. */
public final class Offsets {

    private Offsets() {
    }

    public static ReceiverOffset committable(long offset) {
        return new ConsumerHandler.CommittableOffset(offset);
    }
}
