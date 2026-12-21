/**
 * Fakes of the RabbitMQ AMQP 1.0 Java client (com.rabbitmq.client:amqp-client 0.8.0 and 1.7.0) types the
 * {@code messaging/rabbit} Module hooks or reads, with their names and signatures (research/hooks-verified.md and
 * research/planning-facts.md of the RABBIT-AMQP1 Issue). They are loaded child-first and instrumented by
 * {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}; there is no transport: a fake
 * {@code impl.AmqpConnection} keeps the queues and runs the publish outcomes on its executor.
 */
package com.rabbitmq.client.amqp;
