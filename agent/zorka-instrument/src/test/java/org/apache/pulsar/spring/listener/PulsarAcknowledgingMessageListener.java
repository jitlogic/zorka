package org.apache.pulsar.spring.listener;

/** Fake of the acknowledging record listener. */
public interface PulsarAcknowledgingMessageListener<T> extends PulsarRecordMessageListener<T> {
}
