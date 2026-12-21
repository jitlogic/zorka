/**
 * Fakes of the amqp-client 5.16.1–5.37.1 types the {@code messaging/rabbit} Module hooks or reads, with their names,
 * signatures and delegation (research/hooks-verified.md of the RABBIT Issue). They are loaded child-first and
 * instrumented by {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}; there is no transport: a
 * fake {@code AMQConnection} records what was published.
 */
package com.rabbitmq.client;
