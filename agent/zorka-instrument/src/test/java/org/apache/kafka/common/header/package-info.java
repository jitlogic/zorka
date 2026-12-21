/**
 * Fakes of the kafka-clients types the {@code messaging/kafka} Module reads or hooks, with the names and members of
 * kafka-clients 3.3–4.x (research/kafka-clients-hooks.md of the KAFKA-CLIENT Issue), only those the Probes use. They
 * are loaded child-first and instrumented by {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}.
 */
package org.apache.kafka.common.header;
