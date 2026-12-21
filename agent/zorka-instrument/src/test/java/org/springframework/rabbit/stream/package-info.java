/**
 * Fakes of spring-rabbit-stream (3.0.10 to 4.2.1) types the {@code messaging/rabbit} Module hooks: the
 * {@code RabbitStreamTemplate}, whose {@code send(Message)} converts the Spring message into a stream message
 * (every Spring header becomes an application property, as {@code DefaultStreamMessageConverter} does) and sends it
 * through its producer; loaded child-first and instrumented by {@code TransformingLoader}.
 */
package org.springframework.rabbit.stream;
