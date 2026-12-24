package ch.qos.logback.classic.spi;

/**
 * Fake of Logback's event. The real interface has {@code getLevel()}; this one declares nothing, so that the tests
 * can pass an event without it and a level of a foreign class (the agent reads the level by name).
 */
public interface ILoggingEvent {
}
