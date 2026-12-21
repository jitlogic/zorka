package org.apache.kafka.clients.producer;

import org.apache.kafka.clients.producer.internals.ProducerInterceptors;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * The producer paths of kafka-clients 3.3–4.x: {@code send(r)} calls {@code send(r, null)}, which runs the
 * interceptors and the private {@code doSend}, whose first statement creates the record's {@code AppendCallbacks}.
 * Compiled at release 8, {@code new AppendCallbacks(..)} from here goes through the synthetic bridge constructor of
 * 3.x; with {@code bridge = false} the private constructor is called from inside {@code AppendCallbacks}, as 4.x
 * (nestmates) calls it. Records are not sent anywhere: {@link #complete} plays the sender thread.
 */
public class KafkaProducer<K, V> {

    /** How {@code doSend} ends: appended, a returned {@code FutureFailure}, or a thrown exception. */
    public static final String APPEND = "append";
    public static final String FAILURE = "failure";
    public static final String THROW = "throw";

    private final String clientId;
    private final ProducerInterceptors<K, V> interceptors = new ProducerInterceptors<K, V>();
    private final String mode;
    private final boolean bridge;
    private final List<AppendCallbacks> appended = new ArrayList<AppendCallbacks>();

    public KafkaProducer(String clientId, String mode, boolean bridge) {
        this.clientId = clientId;
        this.mode = mode;
        this.bridge = bridge;
    }

    public Future<RecordMetadata> send(ProducerRecord<K, V> record) {
        return send(record, null);
    }

    public Future<RecordMetadata> send(ProducerRecord<K, V> record, Callback callback) {
        ProducerRecord<K, V> interceptedRecord = interceptors.onSend(record);
        return doSend(interceptedRecord, callback);
    }

    private Future<RecordMetadata> doSend(ProducerRecord<K, V> record, Callback callback) {
        AppendCallbacks appendCallbacks = bridge ? new AppendCallbacks(callback, interceptors, record)
            : new AppendCallbacks(true, callback, interceptors, record);
        Headers headers = record.headers();
        if (headers instanceof RecordHeaders) {
            ((RecordHeaders) headers).setReadOnly();
        }
        if (FAILURE.equals(mode)) {
            TimeoutException e = new TimeoutException("Topic " + record.topic() + " not present in metadata");
            if (callback != null) {
                callback.onCompletion(null, e);
            }
            interceptors.onSendError(record, e);
            return new FutureFailure(e);
        }
        if (THROW.equals(mode)) {
            IllegalStateException e = new IllegalStateException("Cannot perform operation after producer has been closed");
            interceptors.onSendError(record, e);
            throw e;
        }
        synchronized (appended) {
            appended.add(appendCallbacks);
        }
        return appendCallbacks.future;
    }

    /**
     * Completes every appended record on a thread of its own, as the sender thread does: a broker ack with the
     * partition and offset, or the error.
     *
     * @return the number of records completed
     */
    public int complete(final int partition, final long offset, final Exception error) {
        final List<AppendCallbacks> all;
        synchronized (appended) {
            all = new ArrayList<AppendCallbacks>(appended);
            appended.clear();
        }
        Thread sender = new Thread(() -> {
            for (AppendCallbacks ac : all) {
                ac.onCompletion(new RecordMetadata(new TopicPartition(ac.topic, partition),
                    error != null ? -1 : offset), error);
            }
        }, "kafka-producer-network-thread");
        sender.start();
        try {
            sender.join(TimeUnit.SECONDS.toMillis(10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return all.size();
    }

    private static class FutureFailure implements Future<RecordMetadata> {

        private final ExecutionException exception;

        FutureFailure(Exception exception) {
            this.exception = new ExecutionException(exception);
        }

        @Override
        public boolean cancel(boolean interrupt) {
            return false;
        }

        @Override
        public RecordMetadata get() throws ExecutionException {
            throw this.exception;
        }

        @Override
        public RecordMetadata get(long timeout, TimeUnit unit) throws ExecutionException {
            throw this.exception;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean isDone() {
            return true;
        }
    }

    private class AppendCallbacks implements Callback {

        private final Callback userCallback;
        private final ProducerInterceptors<K, V> interceptors;
        private final String topic;
        private final CompletableFuture<RecordMetadata> future = new CompletableFuture<RecordMetadata>();

        private AppendCallbacks(Callback userCallback, ProducerInterceptors<K, V> interceptors,
                                ProducerRecord<K, V> record) {
            this.userCallback = userCallback;
            this.interceptors = interceptors;
            this.topic = record.topic();
        }

        /** The 4.x path: the 4-argument constructor called without the bridge. */
        private AppendCallbacks(boolean direct, Callback userCallback, ProducerInterceptors<K, V> interceptors,
                                ProducerRecord<K, V> record) {
            this(userCallback, interceptors, record);
        }

        @Override
        public void onCompletion(RecordMetadata metadata, Exception exception) {
            interceptors.onAcknowledgement(metadata, exception);
            if (userCallback != null) {
                userCallback.onCompletion(metadata, exception);
            }
            if (exception != null) {
                future.completeExceptionally(exception);
            } else {
                future.complete(metadata);
            }
        }
    }
}
