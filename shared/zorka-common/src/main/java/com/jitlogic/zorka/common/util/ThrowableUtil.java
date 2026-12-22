/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.common.util;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Reads an application exception without ever throwing. Its accessors are application code, which may throw
 * (a recursive one gives a {@link StackOverflowError}), and the tracer must not lose a record or leave its own
 * state broken because of that.
 */
public final class ThrowableUtil {

    private static final StackTraceElement[] NO_STACK = new StackTraceElement[0];

    /** Causes of a hand-made stack trace: a hostile {@code getCause} may never end. */
    private static final int MAX_CAUSES = 8;

    private ThrowableUtil() {
    }

    /** @return the message of {@code t}, {@code null} when it cannot be read */
    public static String message(Throwable t) {
        try {
            return t.getMessage();
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * @return the stack trace of {@code t}, empty when it cannot be read; a {@code null} array or element makes the
     * whole trace unreadable, as a partial one would mislead
     */
    public static StackTraceElement[] stackTrace(Throwable t) {
        try {
            StackTraceElement[] ret = t.getStackTrace();
            if (ret == null) {
                return NO_STACK;
            }
            for (StackTraceElement element : ret) {
                if (element == null) {
                    return NO_STACK;
                }
            }
            return ret;
        } catch (Throwable e) {
            return NO_STACK;
        }
    }

    /** @return the cause of {@code t}, {@code null} when it has none or it cannot be read */
    public static Throwable cause(Throwable t) {
        try {
            return t.getCause();
        } catch (Throwable e) {
            return null;
        }
    }

    /** @return {@code t.toString()}, the class name of {@code t} when that throws or gives {@code null} */
    public static String text(Throwable t) {
        try {
            String ret = t.toString();
            if (ret != null) {
                return ret;
            }
        } catch (Throwable e) {
            // the class name has to do
        }
        return t.getClass().getName();
    }

    /**
     * @return what {@code t.printStackTrace()} prints. That calls {@code toString()} of every cause and suppressed
     * exception too; when any of it throws, the trace is built from what can be read of {@code t} and its causes.
     */
    public static String stackTraceText(Throwable t) {
        try {
            StringWriter sw = new StringWriter(512);
            PrintWriter pw = new PrintWriter(sw);
            t.printStackTrace(pw);
            pw.flush();
            return sw.toString();
        } catch (Throwable e) {
            return readableStackTrace(t);
        }
    }

    private static String readableStackTrace(Throwable t) {
        StringBuilder sb = new StringBuilder();
        append(sb, t);
        Throwable c = cause(t);
        for (int i = 0; i < MAX_CAUSES && c != null; i++, c = cause(c)) {
            sb.append("Caused by: ");
            append(sb, c);
        }
        return sb.toString();
    }

    private static void append(StringBuilder sb, Throwable t) {
        String eol = System.lineSeparator();
        sb.append(text(t)).append(eol);
        for (StackTraceElement element : stackTrace(t)) {
            sb.append("\tat ").append(element).append(eol);
        }
    }
}
