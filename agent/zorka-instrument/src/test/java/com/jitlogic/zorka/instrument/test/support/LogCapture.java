package com.jitlogic.zorka.instrument.test.support;

import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects the agent's log lines from the moment it is started until it is closed. Start it after the fixture: the
 * agent installs its own trappers when it starts. The level of a logger is set through the fixture's properties
 * ({@code log.<logger name>=DEBUG}).
 */
public final class LogCapture implements AutoCloseable {

    private final List<String> lines = new ArrayList<String>();
    private final ZorkaTrapper previous;

    private LogCapture() {
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                String text = ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]);
                synchronized (lines) {
                    lines.add(level + " " + tag + " " + text);
                }
                if (previous != null) {
                    previous.trap(level, tag, msg, e, args);
                }
            }
        });
        synchronized (lines) {
            lines.clear(); // the swap replays the lines the old trapper held
        }
    }

    public static LogCapture start() {
        return new LogCapture();
    }

    /** Lines of that level whose logger's short name is {@code tag}, as {@code "<LEVEL> <tag> <text>"}. */
    public List<String> lines(ZorkaLogLevel level, String tag) {
        List<String> res = new ArrayList<String>();
        String prefix = level + " " + tag + " ";
        synchronized (lines) {
            for (String l : lines) {
                if (l.startsWith(prefix)) {
                    res.add(l);
                }
            }
        }
        return res;
    }

    /** Lines of that level, any logger. */
    public List<String> lines(ZorkaLogLevel level) {
        List<String> res = new ArrayList<String>();
        synchronized (lines) {
            for (String l : lines) {
                if (l.startsWith(level + " ")) {
                    res.add(l);
                }
            }
        }
        return res;
    }

    @Override
    public void close() {
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
    }
}
