package org.springframework.pulsar.listener;

/** Fake of the acknowledging record listener. */
public interface PulsarAcknowledgingMessageListener<T> extends PulsarRecordMessageListener<T> {
}
