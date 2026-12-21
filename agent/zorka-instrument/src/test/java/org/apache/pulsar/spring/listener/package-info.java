/**
 * Fakes of the Spring Pulsar listener types the {@code messaging/pulsar} Module hooks (pulsar-spring 3.0.0-M1
 * names of the Apache successor, the twins of {@code org.springframework.pulsar.listener}). Interface methods are
 * abstract here; the adapters declare every {@code received} themselves, so the tests never depend on default methods
 * being instrumented.
 */
package org.apache.pulsar.spring.listener;
