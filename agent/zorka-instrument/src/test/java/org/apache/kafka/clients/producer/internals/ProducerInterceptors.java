package org.apache.kafka.clients.producer.internals;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;

/** No interceptors: {@code onSend} returns the record as it is. */
public class ProducerInterceptors<K, V> {

    public int acknowledgements;
    public int sendErrors;

    public ProducerRecord<K, V> onSend(ProducerRecord<K, V> record) {
        return record;
    }

    public void onAcknowledgement(RecordMetadata metadata, Exception exception) {
        acknowledgements++;
    }

    public void onSendError(ProducerRecord<K, V> record, Exception exception) {
        sendErrors++;
    }
}
