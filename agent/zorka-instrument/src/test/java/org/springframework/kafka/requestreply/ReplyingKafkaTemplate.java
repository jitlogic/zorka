package org.springframework.kafka.requestreply;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * As spring-kafka's template: {@code sendAndReceive} adds the correlation id and reply topic headers to the request
 * and sends it; the reply is not played.
 */
public class ReplyingKafkaTemplate<K, V, R> {

    private final KafkaProducer<K, V> producer;
    private final String replyTopic;

    public ReplyingKafkaTemplate(KafkaProducer<K, V> producer, String replyTopic) {
        this.producer = producer;
        this.replyTopic = replyTopic;
    }

    public RequestReplyFuture<K, V, R> sendAndReceive(ProducerRecord<K, V> record, Duration replyTimeout) {
        record.headers().add("kafka_correlationId", "c-1".getBytes(StandardCharsets.UTF_8));
        record.headers().add("kafka_replyTopic", replyTopic.getBytes(StandardCharsets.UTF_8));
        producer.send(record);
        return new RequestReplyFuture<K, V, R>();
    }
}
