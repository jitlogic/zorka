package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import org.junit.Test;

import static org.junit.Assert.*;

/** {@link SymbolicException} made of an application exception whose accessors throw or give unusable values. */
public class SymbolicExceptionUnitTest {

    private final SymbolRegistry symbols = new SymbolRegistry();

    private static final StackTraceElement FRAME = new StackTraceElement("com.example.Foo", "bar", "Foo.java", 42);

    /** An exception with a message, one stack frame and a cause, each of which can be made unreadable. */
    private static class Sample extends Exception {
        Sample() {
            super("outer", new IllegalStateException("inner"));
            setStackTrace(new StackTraceElement[]{FRAME});
        }
    }

    private SymbolicException symbolic(Throwable t) {
        SymbolicException ret = new SymbolicException(t, symbols, true);
        assertEquals(t.getClass().getName(), symbols.symbolName(ret.getClassId()));
        return ret;
    }

    private void assertClass(Class<?> expected, SymbolicException actual) {
        assertEquals(expected.getName(), symbols.symbolName(actual.getClassId()));
    }

    @Test
    public void readableExceptionIsRecordedWithItsMessageStackAndOneCause() {
        Throwable t = new Sample();
        t.getCause().initCause(new RuntimeException("deepest"));

        SymbolicException ret = symbolic(t);

        assertEquals("outer", ret.getMessage());
        assertEquals(1, ret.getStackTrace().length);
        assertEquals(42, ret.getStackTrace()[0].getLineNum());
        assertClass(IllegalStateException.class, ret.getCause());
        assertEquals("inner", ret.getCause().getMessage());
        assertNull(ret.getCause().getCause());
    }

    @Test
    public void causeIsNotRecordedWhenNotAskedFor() {
        assertNull(new SymbolicException(new Sample(), symbols, false).getCause());
    }

    @Test
    public void throwingGetMessageLeavesTheMessageNull() {
        SymbolicException ret = symbolic(new Sample() {
            @Override
            public String getMessage() {
                throw new IllegalStateException("hostile");
            }
        });

        assertNull(ret.getMessage());
        assertEquals(1, ret.getStackTrace().length);
        assertClass(IllegalStateException.class, ret.getCause());
    }

    @Test
    public void recursiveGetMessageLeavesTheMessageNull() {
        SymbolicException ret = symbolic(new Sample() {
            @Override
            public String getMessage() {
                return getMessage();
            }
        });

        assertNull(ret.getMessage());
        assertEquals(1, ret.getStackTrace().length);
    }

    @Test
    public void throwingGetStackTraceLeavesTheStackEmpty() {
        SymbolicException ret = symbolic(new Sample() {
            @Override
            public StackTraceElement[] getStackTrace() {
                throw new IllegalStateException("hostile");
            }
        });

        assertEquals(0, ret.getStackTrace().length);
        assertEquals("outer", ret.getMessage());
        assertClass(IllegalStateException.class, ret.getCause());
    }

    @Test
    public void unusableStackTraceLeavesTheStackEmpty() {
        for (final StackTraceElement[] stack : new StackTraceElement[][]{null, {FRAME, null}}) {
            SymbolicException ret = symbolic(new Sample() {
                @Override
                public StackTraceElement[] getStackTrace() {
                    return stack;
                }
            });

            assertEquals(0, ret.getStackTrace().length);
            assertEquals("outer", ret.getMessage());
        }
    }

    @Test
    public void throwingGetCauseLeavesNoCause() {
        SymbolicException ret = symbolic(new Sample() {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("hostile");
            }
        });

        assertNull(ret.getCause());
        assertEquals("outer", ret.getMessage());
        assertEquals(1, ret.getStackTrace().length);
    }

    @Test
    public void causeWithAThrowingGetMessageIsKept() {
        final RuntimeException cause = new RuntimeException() {
            @Override
            public String getMessage() {
                throw new IllegalStateException("hostile");
            }
        };

        SymbolicException ret = symbolic(new Exception("outer", cause));

        assertClass(cause.getClass(), ret.getCause());
        assertNull(ret.getCause().getMessage());
    }
}
