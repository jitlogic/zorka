package org.springframework.kafka.listener;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;

/**
 * As spring-kafka's recoverer: publishes the failed record, with its headers, to {@code <topic>.DLT} on the calling
 * thread, through the kafka-clients producer fake; {@link #failing} makes the publish fail.
 */
public class DeadLetterPublishingRecoverer {

    private final KafkaProducer<Object, Object> producer;

    /** Make {@code accept} throw before it publishes. */
    public boolean failing;

    public DeadLetterPublishingRecoverer(KafkaProducer<Object, Object> producer) {
        this.producer = producer;
    }

    public void accept(ConsumerRecord<?, ?> record, Consumer<?, ?> consumer, Exception exception) {
        if (failing) {
            throw new IllegalStateException("Dead-letter publication failed for " + record.topic());
        }
        ProducerRecord<Object, Object> dlt = new ProducerRecord<Object, Object>(record.topic() + ".DLT", null, null, null);
        for (Header h : record.headers()) {
            dlt.headers().add(h.key(), h.value());
        }
        producer.send(dlt);
    }
}
