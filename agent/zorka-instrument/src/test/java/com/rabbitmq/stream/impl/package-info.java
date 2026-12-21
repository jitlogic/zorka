/**
 * Fakes of the stream-client's implementation classes the {@code messaging/rabbit} Module hooks, with the names,
 * members and private methods the research file lists: {@code StreamProducer} (private {@code doSend}, field
 * {@code stream}), {@code SuperStreamProducer} (field {@code superStream}) and the dispatch methods of
 * {@code ConsumersCoordinator$ClientSubscriptionsManager} of every managed client version (their synthetic lambda
 * names, written out; the fake has no real lambdas). {@code StreamProducer} queues what it was sent; the test
 * completes it, on a thread of its own.
 */
package com.rabbitmq.stream.impl;
