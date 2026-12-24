package com.example.loggingapp;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.spi.StandardLevel;

/** The application of the logging tests; only JDK types in the signatures. */
public final class LoggingScenarios {

    private LoggingScenarios() {
    }

    /** An event of either library with any level object. */
    private static final class Event implements ILoggingEvent, LogEvent {
        private final Object level;

        private Event(Object level) {
            this.level = level;
        }

        public Object getLevel() {
            return level;
        }
    }

    /** An event without {@code getLevel()}. */
    private static final class NoLevelEvent implements ILoggingEvent, LogEvent {
    }

    /** A Logback logger; {@code parent} is one or null. */
    public static Object logger(Object parent) {
        return new Logger((Logger) parent);
    }

    /** A Log4j2 logger config; {@code parent} is one or null. */
    public static Object config(Object parent) {
        return new LoggerConfig((LoggerConfig) parent);
    }

    public static void appender(Object target, Runnable appender) {
        if (target instanceof Logger) {
            ((Logger) target).addAppender(appender);
        } else {
            ((LoggerConfig) target).addAppender(appender);
        }
    }

    public static void logback(Object logger, String level) {
        logbackLevel(logger, Level.toLevel(level));
    }

    public static void logbackLevel(Object logger, Object level) {
        ((Logger) logger).callAppenders(new Event(level));
    }

    public static void logbackWithoutLevel(Object logger) {
        ((Logger) logger).callAppenders(new NoLevelEvent());
    }

    /** An event at a level of the standard level {@code band}, as {@code Logger} logs it. */
    public static void log4j(Object config, String band) {
        log4jLevel(config, level(band));
    }

    /** As {@link #log4j}, under a predicate of the given name or none. */
    public static void log4jAs(Object config, String band, String predicate) {
        ((LoggerConfig) config).logAs(new Event(level(band)), predicate);
    }

    public static void log4jLevel(Object config, Object level) {
        ((LoggerConfig) config).log(new Event(level));
    }

    public static void log4jWithoutLevel(Object config) {
        ((LoggerConfig) config).log(new NoLevelEvent());
    }

    private static org.apache.logging.log4j.Level level(String band) {
        return org.apache.logging.log4j.Level.forName("L_" + band, StandardLevel.valueOf(band));
    }
}
