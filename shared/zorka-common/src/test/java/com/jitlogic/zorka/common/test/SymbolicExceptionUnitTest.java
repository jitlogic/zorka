package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.tracedata.ExceptionMessageRule;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import org.junit.Test;

import java.util.Collections;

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

    /** Its message stands for a provider's response that quotes the prompt. */
    private static class Secret extends RuntimeException {
        Secret() {
            super("prompt");
            setStackTrace(new StackTraceElement[]{FRAME});
        }

        Secret(Throwable cause) {
            super("prompt", cause);
        }
    }

    private final ExceptionMessageRule rule =
            new ExceptionMessageRule(Collections.singletonList(Secret.class.getName()));

    private SymbolicException symbolic(Throwable t, ExceptionMessageRule r) {
        return new SymbolicException(t, symbols, true, r);
    }

    @Test
    public void exceptionOfAConfiguredPrefixIsRecordedWithoutItsMessage() {
        Secret t = new Secret();
        t.initCause(new IllegalStateException("inner"));

        SymbolicException ret = symbolic(t, rule);

        assertNull(ret.getMessage());
        assertClass(Secret.class, ret);
        assertEquals(1, ret.getStackTrace().length);
        assertClass(IllegalStateException.class, ret.getCause());
        assertEquals("an ordinary cause keeps its message", "inner", ret.getCause().getMessage());
    }

    @Test
    public void wrapperOfAConfiguredExceptionLosesItsMessageAndSoDoesItsCause() {
        SymbolicException ret = symbolic(new RuntimeException(new Secret()), rule);

        assertNull(ret.getMessage());
        assertClass(RuntimeException.class, ret);
        assertTrue(ret.getStackTrace().length > 0);
        assertClass(Secret.class, ret.getCause());
        assertNull(ret.getCause().getMessage());
    }

    @Test
    public void wrapperOfAWrapperLosesItsMessageAndSoDoesItsCause() {
        SymbolicException ret = symbolic(new Exception("outer", new RuntimeException(new Secret())), rule);

        assertNull(ret.getMessage());
        assertClass(RuntimeException.class, ret.getCause());
        assertNull(ret.getCause().getMessage());
    }

    @Test
    public void exceptionWithoutAConfiguredClassKeepsItsMessages() {
        SymbolicException ret = symbolic(new Sample(), rule);

        assertEquals("outer", ret.getMessage());
        assertEquals("inner", ret.getCause().getMessage());
    }

    @Test
    public void ruleWithoutPrefixesHidesNothing() {
        ExceptionMessageRule empty = new ExceptionMessageRule(Collections.singletonList(" "));

        assertFalse(empty.hides(new Secret()));
        assertFalse(ExceptionMessageRule.NONE.hides(new Secret()));
        assertEquals("prompt", symbolic(new Secret(), ExceptionMessageRule.NONE).getMessage());
    }

    @Test
    public void getMessageOfAHiddenExceptionIsNotCalled() {
        SymbolicException ret = symbolic(new Secret() {
            @Override
            public String getMessage() {
                throw new AssertionError("called");
            }
        }, new ExceptionMessageRule(Collections.singletonList(getClass().getName() + "$")));

        assertNull(ret.getMessage());
    }

    @Test
    public void throwingGetCauseCountsAsNoMatch() {
        Throwable t = new Sample() {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("hostile");
            }
        };

        assertFalse(rule.hides(t));
        assertEquals("outer", symbolic(t, rule).getMessage());
    }

    @Test(timeout = 10000)
    public void walkOfCyclicCausesEnds() {
        RuntimeException a = new RuntimeException("a");
        a.initCause(new RuntimeException("b", a));

        assertFalse(rule.hides(a));
        assertEquals("a", symbolic(a, rule).getMessage());
    }

    @Test
    public void walkStopsAfter32Exceptions() {
        Throwable within = new Secret();
        for (int i = 0; i < 31; i++) {
            within = new RuntimeException("w", within);
        }

        assertTrue(rule.hides(within));
        assertFalse(rule.hides(new RuntimeException("w", within)));
    }

    @Test
    public void markedExceptionIsRecordedWithoutItsMessage() {
        final Throwable marked = new Sample();

        SymbolicException ret = symbolic(marked, ExceptionMessageRule.NONE.orIf(t -> t == marked));

        assertNull(ret.getMessage());
        assertClass(marked.getClass(), ret);
        assertEquals("an unmarked cause keeps its message", "inner", ret.getCause().getMessage());
    }

    @Test
    public void wrapperOfAMarkedExceptionLosesItsMessageAndSoDoesItsCause() {
        final Throwable marked = new IllegalStateException("ticket");

        SymbolicException ret = symbolic(new RuntimeException(marked), rule.orIf(t -> t == marked));

        assertNull(ret.getMessage());
        assertClass(RuntimeException.class, ret);
        assertNull(ret.getCause().getMessage());
    }

    @Test
    public void prefixesStillCountWithAPredicate() {
        ExceptionMessageRule both = rule.orIf(t -> false);

        assertNull(symbolic(new Secret(), both).getMessage());
        assertEquals("outer", symbolic(new Sample(), both).getMessage());
    }
}
