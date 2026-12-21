package reactor.kafka.receiver;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

/** Fake of reactor-kafka's {@code ReceiverRecord}: the record the receiver emits, with its offset. */
public class ReceiverRecord<K, V> extends ConsumerRecord<K, V> {

    private final ReceiverOffset receiverOffset;

    public ReceiverRecord(ConsumerRecord<K, V> record, ReceiverOffset receiverOffset) {
        super(record.topic(), record.partition(), record.offset());
        for (Header h : record.headers()) {
            headers().add(h);
        }
        this.receiverOffset = receiverOffset;
    }

    public ReceiverOffset receiverOffset() {
        return receiverOffset;
    }
}
