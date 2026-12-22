package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.FileTrapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.ZorkaLogLevel;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Formattable;
import java.util.Formatter;

import static org.junit.Assert.*;

/**
 * What {@link FileTrapper} writes for an exception that cannot be printed. A hostile exception is never handed to
 * JUnit, which could not print it.
 */
public class FileTrapperUnitTest {

    private static final StackTraceElement FRAME = new StackTraceElement("com.example.Foo", "bar", "Foo.java", 42);

    private static final String NL = System.lineSeparator();

    /** Length of the timestamp and the space after it. */
    private static final int TSTAMP = "yyyy-MM-dd HH:mm:ss ".length();

    /** {@code getMessage} throws, so {@code toString} does too. */
    private static class Hostile extends RuntimeException {
        Hostile() {
            setStackTrace(new StackTraceElement[]{FRAME});
        }

        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** @return what one call of {@code trap} writes, without the timestamp */
    private String trapped(boolean logExceptions, String msg, Throwable e, Object... args) throws IOException {
        File log = new File(tmp.getRoot(), "test.log");
        FileTrapper trapper = FileTrapper.rolling(ZorkaLogLevel.INFO, log.getPath(), 1, 1024 * 1024, logExceptions);
        trapper.open();
        try {
            trapper.trap(ZorkaLogLevel.INFO, "tag", msg, e, args);
            trapper.runCycle();
        } finally {
            trapper.close();
        }
        return new String(Files.readAllBytes(log.toPath()), Charset.defaultCharset()).substring(TSTAMP);
    }

    @Test(timeout = 10000)
    public void printableExceptionIsLoggedWithItsTextAndStackTrace() throws IOException {
        Throwable e = new RuntimeException("boom");
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw, true));

        assertEquals(ZorkaLogLevel.INFO + " tag message [java.lang.RuntimeException: boom]\n" + sw + NL,
                trapped(true, "message", e));
    }

    @Test(timeout = 10000)
    public void hostileExceptionIsLoggedByItsClassName() throws IOException {
        assertEquals(ZorkaLogLevel.INFO + " tag message [" + Hostile.class.getName() + "]" + NL,
                trapped(false, "message", new Hostile()));
    }

    @Test(timeout = 10000)
    public void hostileExceptionIsLoggedWithItsFrames() throws IOException {
        String name = Hostile.class.getName();

        assertEquals(ZorkaLogLevel.INFO + " tag message [" + name + "]\n" + name + NL + "\tat " + FRAME + NL + NL,
                trapped(true, "message", new Hostile()));
    }

    @Test(timeout = 10000)
    public void hostileExceptionOfFormattingIsNamedInTheLine() throws IOException {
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
                trapped(true, "%s", null, arg));
    }

    @Test(timeout = 10000)
    public void recursiveExceptionGivenAsAFormatArgumentStillGivesALine() throws IOException {
        Throwable recursive = new RuntimeException() {
            @Override
            public String getMessage() {
                return getMessage();
            }
        };

        assertEquals(ZorkaLogLevel.INFO + " tag Invalid format '%s' [<ERR: null>]: java.lang.StackOverflowError" + NL,
                trapped(true, "%s", null, recursive));
    }
}
