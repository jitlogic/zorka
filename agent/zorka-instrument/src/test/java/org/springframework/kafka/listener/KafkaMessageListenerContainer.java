package org.springframework.kafka.listener;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The listener paths of spring-kafka 3.0 – 4.2 that the Probes hook, with the real signatures: the private inner
 * {@code ListenerConsumer} runs {@code doInvokeRecordListener} (one call per delivery of a record, which catches the
 * listener's exception, hands it to the error handler and returns normally) and {@code doInvokeBatchListener}. The
 * error handler is {@code DefaultErrorHandler}'s: a failed record is redelivered (the test plays the next poll) until
 * {@link #maxAttempts} deliveries failed, then handed to the {@link #recoverer}.
 */
public class KafkaMessageListenerContainer<K, V> {

    /** The record listener. */
    public interface RecordListener<K, V> {
        void onMessage(ConsumerRecord<K, V> record);
    }

    /** The batch listener. */
    public interface BatchListener<K, V> {
        void onMessage(List<ConsumerRecord<K, V>> records);
    }

    private final String groupId;
    private final Map<String, Integer> failures = new HashMap<String, Integer>();

    public RecordListener<K, V> recordListener;
    public BatchListener<K, V> batchListener;
    public DeadLetterPublishingRecoverer recoverer;
    /** Deliveries of one record before it is recovered. */
    public int maxAttempts = 3;
    /** Set by the error handler: the failed record is sought back and comes again with the next poll. */
    public boolean redeliver;

    public KafkaMessageListenerContainer(String groupId) {
        this.groupId = groupId;
    }

    /** One delivery of a record by the container's consumer thread. @return true when it comes again */
    public boolean deliver(ConsumerRecord<K, V> record) {
        redeliver = false;
        new ListenerConsumer().doInvokeRecordListener(record, java.util.Collections.<ConsumerRecord<K, V>>emptyList().iterator());
        return redeliver;
    }

    /** One delivery of a batch; {@code list} is null for a listener of {@code ConsumerRecords}. */
    public void deliverBatch(ConsumerRecords<K, V> records, List<ConsumerRecord<K, V>> list) {
        new ListenerConsumer().doInvokeBatchListener(records, list);
    }

    private final class ListenerConsumer {

        private final String consumerGroupId = KafkaMessageListenerContainer.this.groupId;

        private RuntimeException doInvokeRecordListener(ConsumerRecord<K, V> record, Iterator<ConsumerRecord<K, V>> iterator) {
            try {
                invokeOnMessage(record);
            } catch (RuntimeException e) {
                invokeErrorHandler(record, iterator, e);
            }
            return null;
        }

        private void invokeOnMessage(ConsumerRecord<K, V> record) {
            try {
                recordListener.onMessage(record);
            } catch (RuntimeException e) {
                throw new ListenerExecutionFailedException("Listener failed", e);
            }
        }

        private void invokeErrorHandler(ConsumerRecord<K, V> record, Iterator<ConsumerRecord<K, V>> iterator,
                                        RuntimeException thrownException) {
            String key = record.topic() + "-" + record.partition() + "@" + record.offset();
            int n = failures.merge(key, 1, Integer::sum);
            if (n < maxAttempts || recoverer == null) {
                redeliver = true;
                return;
            }
            failures.remove(key);
            try {
                recoverer.accept(record, null, thrownException);
            } catch (RuntimeException e) {
                failures.put(key, n - 1);
                redeliver = true;
            }
        }

        private RuntimeException doInvokeBatchListener(ConsumerRecords<K, V> records, List<ConsumerRecord<K, V>> recordList) {
            try {
                invokeBatchOnMessage(records, recordList);
            } catch (RuntimeException e) {
                invokeBatchErrorHandler(records, recordList, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }

        private void invokeBatchOnMessage(ConsumerRecords<K, V> records, List<ConsumerRecord<K, V>> recordList)
            throws InterruptedException {
            try {
                batchListener.onMessage(recordList);
            } catch (RuntimeException e) {
                throw new ListenerExecutionFailedException("Listener failed", e);
            }
        }

        private void invokeBatchErrorHandler(ConsumerRecords<K, V> records, List<ConsumerRecord<K, V>> recordList,
                                             RuntimeException thrownException) {
            redeliver = true;
        }
    }
}
