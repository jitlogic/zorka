package com.example.reactorkafkaapp;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import reactor.kafka.receiver.ReceiverOffset;
import reactor.kafka.receiver.ReceiverRecord;
import reactor.kafka.receiver.internals.Offsets;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * What a reactor-kafka receiver and the application do with {@code ReceiverRecord}s, through the fakes; the tests
 * reach it through {@code TransformingLoader.call} with JDK types only. Emitted records are kept, so later calls can acknowledge or commit them.
 */
public final class ReactorKafkaScenarios {

    private static final List<ReceiverRecord<String, String>> EMITTED = new ArrayList<ReceiverRecord<String, String>>();

    private ReactorKafkaScenarios() {
    }

    /** The receiver emits a record ({@code traceparent} may be null); its index in the emitted list. */
    public static synchronized int emit(String topic, int partition, long offset, String traceparent) {
        ConsumerRecord<String, String> cr = new ConsumerRecord<String, String>(topic, partition, offset);
        if (traceparent != null) {
            cr.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
        }
        EMITTED.add(new ReceiverRecord<String, String>(cr, Offsets.committable(offset)));
        return EMITTED.size() - 1;
    }

    private static synchronized ReceiverOffset offset(int index) {
        return EMITTED.get(index).receiverOffset();
    }

    public static void acknowledge(int index) {
        offset(index).acknowledge();
    }

    /** {@code commit()}; its Mono is not subscribed, as the Probe does not either. */
    public static boolean commit(int index) {
        return offset(index).commit() != null;
    }
}
