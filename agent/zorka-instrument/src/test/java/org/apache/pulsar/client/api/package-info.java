/**
 * Fakes of the pulsar-client API types the {@code messaging/pulsar} Module hooks, with the names and members of
 * pulsar-client 3.1.3 / 4.2.5 (research/hook-verification.md of the PULSAR Issue), only those the Probes read. They
 * are loaded child-first and instrumented by {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader};
 * the fake application plays the broker.
 */
package org.apache.pulsar.client.api;
