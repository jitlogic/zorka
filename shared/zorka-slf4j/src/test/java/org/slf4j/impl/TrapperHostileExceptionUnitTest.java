package org.slf4j.impl;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Formattable;
import java.util.Formatter;

import static org.junit.Assert.*;

/**
 * {@link ConsoleTrapper} and {@link MemoryTrapper} given an exception that cannot be printed. A hostile exception is
 * never handed to JUnit, which could not print it.
 */
public class TrapperHostileExceptionUnitTest {

    private static final String NL = System.lineSeparator();

    /** Length of the timestamp and the space after it. */
    private static final int TSTAMP = "yyyy-MM-dd HH:mm:ss ".length();

    /** {@code getMessage} throws, so {@code toString} does too. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    /** @return what one call of {@link ConsoleTrapper#trap} prints, without the timestamp */
    private static String console(String msg, Throwable e, Object... args) {
        PrintStream previous = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true));
        try {
            new ConsoleTrapper().trap(ZorkaLogLevel.INFO, "tag", msg, e, args);
        } finally {
            System.setOut(previous);
        }
        return buf.toString().substring(TSTAMP);
    }

    private static String memory(Throwable e) {
        MemoryTrapper trapper = new MemoryTrapper();
        trapper.trap(ZorkaLogLevel.INFO, "tag", "message", e);
        return trapper.getAll().get(0).toString();
    }

    @Test
    public void consoleTrapperNamesTheClassOfAHostileException() {
        assertEquals(ZorkaLogLevel.INFO + " tag message [" + Hostile.class.getName() + "]\n" + NL,
                console("message", new Hostile()));
    }

    @Test
    public void consoleTrapperPrintsTheStackTraceUpToAHostileCause() {
        Throwable e = new RuntimeException("outer", new Hostile());
        e.setStackTrace(new StackTraceElement[]{new StackTraceElement("com.example.Foo", "bar", "Foo.java", 42)});

        assertEquals(ZorkaLogLevel.INFO + " tag message [java.lang.RuntimeException: outer]\n"
                        + "java.lang.RuntimeException: outer" + NL + "\tat com.example.Foo.bar(Foo.java:42)" + NL + NL,
                console("message", e));
    }

    @Test
    public void consoleTrapperNamesAHostileExceptionOfFormatting() {
        Formattable arg = new Formattable() {
            @Override
            public void formatTo(Formatter formatter, int flags, int width, int precision) {
                throw new Hostile();
            }

            @Override
            public String toString() {
                return "arg";
            }
        };

        assertEquals(ZorkaLogLevel.INFO + " tag Invalid format '%s' [arg]: " + Hostile.class.getName() + NL,
                console("%s", null, arg));
    }

    @Test(timeout = 10000)
    public void consoleTrapperLogsAHostileExceptionGivenAsAFormatArgument() {
        Throwable recursive = new RuntimeException() {
            @Override
            public String getMessage() {
                return getMessage();
            }
        };

        assertEquals(ZorkaLogLevel.INFO + " tag Invalid format '%s' [[toString() failed: " + Hostile.class.getName() + "]]: "
                + Hostile.class.getName() + NL, console("%s", null, new HostileArgument()));
        assertEquals(ZorkaLogLevel.INFO + " tag Invalid format '%s' [[toString() failed: java.lang.StackOverflowError]]: "
                + "java.lang.StackOverflowError" + NL, console("%s", null, recursive));
    }

    /** Its {@code toString} throws a hostile exception. */
    private static class HostileArgument extends RuntimeException {
        @Override
        public String toString() {
            throw new Hostile();
        }
    }

    @Test
    public void memoryTrapperMessageNamesTheClassOfAHostileException() {
        assertEquals(ZorkaLogLevel.INFO + " tag message " + Hostile.class.getName(), memory(new Hostile()));
    }

    @Test
    public void memoryTrapperMessageOfAPrintableOrNoExceptionIsAsBefore() {
        assertEquals(ZorkaLogLevel.INFO + " tag message java.lang.RuntimeException: boom",
                memory(new RuntimeException("boom")));
        assertEquals(ZorkaLogLevel.INFO + " tag message null", memory(null));
    }
}
