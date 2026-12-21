/**
 * Fakes of the Qpid ProtonJ2 client types the {@code messaging/amqp} Module hooks, with the names and members of
 * protonj2-client 1.1.0/1.4.0 (research/hooks-verified.md and research/planning-facts.md of the AMQP Issue). They are
 * loaded child-first and instrumented by {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}; they
 * hold no transport: the fake application plays the broker.
 */
package org.apache.qpid.protonj2.client;
