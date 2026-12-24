package com.jitlogic.zorka.instrument.spring.batch;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.WrappedProbes;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whatever the processors of {@code spring/batch} do and whatever they meet, jobs and steps run as without the agent.
 */
public class BatchFaultUnitTest extends BatchTestBase {

    private static final List<Throwable> FAILURES =
        Collections.<Throwable>singletonList(new IllegalStateException("failure"));

    private int faults;
    private int ran;
    /** Number of the next processor given to {@link #only}. */
    private int next;

    /** A completed, a failed and a throwing run of a job with a step, in both versions. */
    private void assertRunsUnchanged() {
        for (int major : new int[] {5, 6}) {
            for (String status : new String[] {"COMPLETED", "FAILED"}) {
                int before = ran;
                assertNotNull(job(major, status, FAILURES, () -> {
                    assertNotNull(step(major, status, FAILURES, () -> ran++));
                    ran++;
                }));
                assertEquals("job and step ran", before + 2, ran);
            }
            Error e = new AssertionError("app");
            try {
                job(major, "COMPLETED", FAILURES, () -> step(major, "COMPLETED", FAILURES, () -> {
                    throw e;
                }));
            } catch (AssertionError caught) {
                assertSame(e, caught);
                continue;
            }
            fail("no error");
        }
    }

    /** Wraps the processor with this number only, so that the ones ahead of it work and it is reached. */
    private UnaryOperator<SpyProcessor> only(int number, UnaryOperator<SpyProcessor> wrap) {
        next = 0;
        return p -> next++ == number ? wrap.apply(p) : p;
    }

    private void assertHarmless(UnaryOperator<SpyProcessor> wrap) throws Exception {
        for (String probe : new String[] {"BATCH_JOB", "BATCH_STEP"}) {
            int number = 0;
            do {
                start("zorka.log.exceptions", "no");
                faults = 0;
                WrappedProbes.replace(f, probe, only(number, wrap));
                assertRunsUnchanged();
                assertTrue(probe + " processor " + number, faults > 0);
                stopAgent();
            } while (++number < next);
        }
    }

    @Test
    public void aProcessorThatThrowsLeavesTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void aProcessorThatFailsAfterItsWorkLeavesTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            p.process(rec);
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void aProcessorThatReturnsNullLeavesTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            return null;
        });
    }

    @Test
    public void executionsWhoseGettersThrowRunAsWithoutTheAgent() {
        start();

        call("hostile", (Runnable) () -> ran++);

        assertEquals("a job and a step of both versions", 4, ran);
        assertEquals(4, spans("job").size());
        assertTrue(samples(LAST_SUCCESS).isEmpty());
        assertFalse("the counts that can be read", samples(STEP_ITEMS).isEmpty());
        assertTrue(GaugeScrape.containing(samples(STEP_ITEMS), "\"read\"").isEmpty());
    }

    @Test
    public void runsWithoutAnExecutionAreLeftAlone() {
        start();

        call("withoutExecution", (Runnable) () -> ran++);

        assertEquals("a job and a step of both versions", 4, ran);
        assertTrue(samples(LAST_SUCCESS).isEmpty());
        assertTrue(samples(STEP_ITEMS).isEmpty());
    }
}
