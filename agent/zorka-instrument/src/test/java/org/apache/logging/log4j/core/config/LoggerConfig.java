package org.apache.logging.log4j.core.config;

import org.apache.logging.log4j.core.LogEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake of Log4j2's logger config: {@code processLogEvent} (private, as up to 2.20) calls the appenders, then the
 * parent config's {@code log}, a nested call on the same thread.
 */
public class LoggerConfig {
    protected enum LoggerConfigPredicate {
        ALL, ASYNCHRONOUS_ONLY, SYNCHRONOUS_ONLY
    }

    private final LoggerConfig parent;
    private final List<Runnable> appenders = new ArrayList<Runnable>();

    public LoggerConfig(LoggerConfig parent) {
        this.parent = parent;
    }

    public void addAppender(Runnable appender) {
        appenders.add(appender);
    }

    public void log(LogEvent event) {
        log(event, LoggerConfigPredicate.ALL);
    }

    /** Test entry point: the predicate by name, null for none. */
    public void logAs(LogEvent event, String predicate) {
        log(event, predicate == null ? null : LoggerConfigPredicate.valueOf(predicate));
    }

    protected void log(LogEvent event, LoggerConfigPredicate predicate) {
        processLogEvent(event, predicate);
    }

    private void processLogEvent(LogEvent event, LoggerConfigPredicate predicate) {
        for (Runnable appender : appenders) {
            appender.run();
        }
        if (parent != null) {
            parent.log(event, predicate);
        }
    }
}
