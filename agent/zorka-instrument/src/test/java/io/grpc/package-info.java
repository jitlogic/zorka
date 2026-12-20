/**
 * Fakes of the grpc-java types the {@code libs/grpc} Module hooks, with the names and members of grpc-java
 * (research/grpc-hooks.md of the GRPC Issue). They are loaded child-first and instrumented by
 * {@code com.jitlogic.zorka.instrument.test.support.TransformingLoader}; they hold no transport.
 */
package io.grpc;
