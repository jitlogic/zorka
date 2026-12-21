/**
 * Fakes of the RabbitMQ stream-client (0.8.0 to 1.12.0) public types the {@code messaging/rabbit} Module hooks or
 * reads, with their names and signatures (research/hooks-verified.md of the RABBIT-STREAM Issue). They are loaded
 * child-first and instrumented by {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}; there is
 * no transport: the fake {@code impl.StreamProducer} queues what it was sent and the test completes it.
 */
package com.rabbitmq.stream;
