package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@link ProcessorFaults}: sees a processor that threw, although the dispatch contained it. */
public class ProcessorFaultsUnitTest {

    private static final String APP = "com.example.fakeapp.FakeAppClass";

    private static InstrumentFixture fixture() {
        return InstrumentFixture.builder().catalog(TestModules.catalog()).modules("test/faulty").tracer(true).start();
    }

    private static void call(InstrumentFixture f, String sdef, String method, Object arg) throws Throwable {
        new NestedCalls(f).call(sdef, APP, method, new Object[]{arg}, null);
    }

    /** @return the message {@code assertNone} fails with */
    private static String failureOf(InstrumentFixture f) {
        try {
            ProcessorFaults.assertNone(f);
        } catch (AssertionError e) {
            return e.getMessage();
        }
        fail("assertNone passed");
        return null;
    }

    @Test
    public void passesWhenNoProcessorThrew() throws Throwable {
        try (InstrumentFixture f = fixture()) {
            call(f, "TEST_SAFE_DYN", "dyning", "x");

            ProcessorFaults.assertNone(f);
        }
    }

    @Test
    public void failsWhenAModuleProcessorThrewThoughSpyErrorsDoesNotSeeIt() throws Throwable {
        try (InstrumentFixture f = fixture()) {
            call(f, "TEST_FAULTY_TOSTRING", "toStringing", null);

            assertEquals(0, f.spyErrors());
            String message = failureOf(f);
            assertTrue(message, message.contains("test/faulty"));
            assertTrue(message, message.contains("TEST_FAULTY_TOSTRING"));
            // one count per Module, not one per definition that shares it
            ProcessorFaults.assertCount(f, 1);
        }
    }

    @Test(expected = AssertionError.class)
    public void failsOnAnotherCountThanExpected() throws Throwable {
        try (InstrumentFixture f = fixture()) {
            ProcessorFaults.assertCount(f, 1);
        }
    }

    @Test
    public void failsWhenAnErrorEscapedTheDispatch() {
        try (InstrumentFixture f = fixture()) {
            AgentDiagnostics.inc(AgentDiagnostics.SPY_ERRORS);

            assertEquals(1, f.spyErrors());
            String message = failureOf(f);
            assertTrue(message, message.contains("SPY_ERRORS"));
        }
    }
}
