package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ThrowableUtil;
import org.junit.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.Assert.*;

/**
 * The text and the stack trace of an application exception that cannot be printed. A hostile exception is never
 * handed to JUnit, which could not print it.
 */
public class ThrowableUtilUnitTest {

    private static final StackTraceElement FRAME = new StackTraceElement("com.example.Foo", "bar", "Foo.java", 42);

    private static final String NL = System.lineSeparator();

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

    private static class Recursive extends RuntimeException {
        @Override
        public String getMessage() {
            return getMessage();
        }
    }

    private static class NullToString extends RuntimeException {
        @Override
        public String toString() {
            return null;
        }
    }

    /** Nothing of it can be read. */
    private static class Sealed extends Hostile {
        @Override
        public StackTraceElement[] getStackTrace() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("hostile");
        }
    }

    /** A new hostile cause every time it is asked. */
    private static class Endless extends Hostile {
        @Override
        public synchronized Throwable getCause() {
            return new Endless();
        }
    }

    private static String printed(Throwable t) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
            n++;
        }
        return n;
    }

    @Test
    public void printableExceptionIsPrintedAsUsual() {
        Throwable t = new RuntimeException("outer", new IllegalStateException("inner"));

        assertEquals(t.toString(), ThrowableUtil.text(t));
        assertEquals(printed(t), ThrowableUtil.stackTraceText(t));
    }

    @Test
    public void exceptionWithoutATextIsNamedByItsClass() {
        assertEquals(Hostile.class.getName(), ThrowableUtil.text(new Hostile()));
        assertEquals(Recursive.class.getName(), ThrowableUtil.text(new Recursive()));
        assertEquals(NullToString.class.getName(), ThrowableUtil.text(new NullToString()));
    }

    @Test
    public void stackTraceOfAHostileExceptionHasItsClassAndFrames() {
        assertEquals(Hostile.class.getName() + NL + "\tat " + FRAME + NL,
                ThrowableUtil.stackTraceText(new Hostile()));
    }

    @Test
    public void hostileCauseOfAPrintableExceptionIsNamed() {
        Throwable t = new RuntimeException("outer", new Hostile());
        t.setStackTrace(new StackTraceElement[]{FRAME});

        assertEquals("java.lang.RuntimeException: outer" + NL + "\tat " + FRAME + NL
                        + "Caused by: " + Hostile.class.getName() + NL + "\tat " + FRAME + NL,
                ThrowableUtil.stackTraceText(t));
    }

    @Test
    public void exceptionOfWhichNothingCanBeReadIsNamed() {
        assertEquals(Sealed.class.getName() + NL, ThrowableUtil.stackTraceText(new Sealed()));
    }

    @Test(timeout = 10000)
    public void endlessCausesAreCutOff() {
        String ret = ThrowableUtil.stackTraceText(new Endless());

        assertEquals(8, count(ret, "Caused by: " + Endless.class.getName()));
    }
}
