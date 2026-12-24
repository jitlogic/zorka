package com.jitlogic.zorka.instrument.spring.task;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.test.support.WrappedProbes;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Whatever the processors of {@code spring/task} do and whatever they meet, tasks run as without the agent. */
public class TaskFaultUnitTest extends TaskTestBase {

    private int faults;
    /** Number of the next processor given to {@link #only}. */
    private int next;

    /** A good task, and one that fails with the application's own exception at each of its steps. */
    private void assertTasksUnchanged() {
        assertEquals(Arrays.asList("create", "startup", "complete", "close"), run(null));
        assertEquals(Collections.singletonList("create"), run("create"));
        assertEquals(Arrays.asList("create", "startup", "complete", "close"), run("startup"));
        assertEquals(Arrays.asList("create", "startup", "complete", "complete", "close"), run("complete"));
    }

    /**
     * Starts, ends and stops a task.
     *
     * @param failing step that throws at its first call
     * @return the steps it did
     */
    private List<String> run(String failing) {
        List<String> steps = new ArrayList<String>();
        RuntimeException e = new IllegalStateException("app");
        Object task = task(0, step -> {
            steps.add(step);
            if (step.equals(failing) && Collections.frequency(steps, step) == 1) {
                throw e;
            }
        });
        int thrown = 0;
        for (String method : new String[] {"start", "ready", "stop"}) {
            try {
                call(method, task);
            } catch (RuntimeException caught) {
                assertSame(e, caught);
                thrown++;
            }
        }
        assertEquals("exceptions", failing != null ? 1 : 0, thrown);
        return steps;
    }

    /** Wraps the processor with this number only, so that the ones ahead of it work and it is reached. */
    private UnaryOperator<SpyProcessor> only(int number, UnaryOperator<SpyProcessor> wrap) {
        next = 0;
        return p -> next++ == number ? wrap.apply(p) : p;
    }

    private void assertHarmless(UnaryOperator<SpyProcessor> wrap) throws Exception {
        for (String probe : new String[] {"TASK_START", "TASK_END"}) {
            int number = 0;
            do {
                start("zorka.log.exceptions", "no");
                faults = 0;
                WrappedProbes.replace(f, probe, only(number, wrap));
                assertTasksUnchanged();
                assertTrue(probe + " processor " + number, faults > 0);
                stopAgent();
            } while (++number < next);
        }
    }

    @Test
    public void aProcessorThatThrowsLeavesTheTasksUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void aProcessorThatFailsAfterItsWorkLeavesTheTasksUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            p.process(rec);
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void aProcessorThatReturnsNullLeavesTheTasksUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            return null;
        });
    }

    @Test
    public void anExecutionWithFieldsOfOtherTypesHasASpanWithoutThem() {
        start();
        List<Object> tasks = Arrays.asList(
            call("task", "id", "0", 5, "yesterday", new Object(), GOOD),
            call("task", new Object(), 0L, new Object(), 1L, 2L, GOOD),
            call("taskOf", "no execution", GOOD));

        for (Object task : tasks) {
            call("start", task);
            call("ready", task);
        }

        assertEquals(tasks.size(), spans("job").size());
        assertNull(attr(spans("job").get(0), "job.name"));
        assertNull(attr(spans("job").get(0), "job.execution.id"));
        assertNull(attr(spans("job").get(0), "job.exit_code"));
        assertTrue(samples(DURATION).isEmpty());
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }
}
