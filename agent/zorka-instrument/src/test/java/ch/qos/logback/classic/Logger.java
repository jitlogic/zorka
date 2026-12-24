package ch.qos.logback.classic;

import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.ArrayList;
import java.util.List;

/** Fake of Logback's logger: additivity is a loop over the parents inside one {@code callAppenders} call. */
public class Logger {
    private final Logger parent;
    private final List<Runnable> appenders = new ArrayList<Runnable>();

    public Logger(Logger parent) {
        this.parent = parent;
    }

    public void addAppender(Runnable appender) {
        appenders.add(appender);
    }

    public void callAppenders(ILoggingEvent event) {
        for (Logger l = this; l != null; l = l.parent) {
            for (Runnable appender : l.appenders) {
                appender.run();
            }
        }
    }
}
