/**
 * Fakes of the Spring Pulsar listener types the {@code messaging/pulsar} Module hooks (spring-pulsar 1.0.12 / 2.0.8
 * names; the Apache successor's twins live under {@code org.apache.pulsar.spring.listener}). Interface methods are
 * abstract here; the adapters declare every {@code received} themselves, so the tests never depend on default methods
 * being instrumented.
 */
package org.springframework.pulsar.listener;
