/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.libs.quartz;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.test.support.WrappedProbes;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whatever the processors of {@code libs/quartz} do and whatever they meet, jobs and misfire notifications return or
 * throw what they do without the agent.
 */
public class QuartzFaultUnitTest extends QuartzTestBase {

    private static final String[] PROBES = {"QUARTZ_JOB_EXECUTE", "QUARTZ_MISFIRE"};

    private int faults;
    private int ran;

    /** A good and a failing run of a job, and a good and a failing misfire notification. */
    private void assertCallsUnchanged() {
        int before = ran;
        execute("plain", "j1", FIRED, PLANNED, () -> ran++);
        Exception checked = jobFailure();
        try {
            execute("plain", "j1", FIRED, PLANNED, () -> {
                throw checked;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(checked, e.getCause());
        }
        misfire("j1", () -> ran++);
        RuntimeException unchecked = new IllegalStateException("app");
        try {
            misfire("j1", () -> {
                throw unchecked;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(unchecked, e);
        }
        assertEquals(before + 2, ran);
    }

    private void assertHarmless(UnaryOperator<SpyProcessor> wrap) throws Exception {
        for (String probe : PROBES) {
            start("zorka.log.exceptions", "no");
            faults = 0;
            WrappedProbes.replace(f, probe, wrap);
            assertCallsUnchanged();
            assertTrue(probe, faults > 0);
            stopAgent();
        }
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveTheCallsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            p.process(rec);
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            return null;
        });
    }

    @Test
    public void timesThatAreNoDatesGiveNoDelay() {
        start();
        Set<String> replaced = new HashSet<>();
        WrappedProbes.replace(f, "QUARTZ_JOB_EXECUTE", p -> rec -> {
            Map<String, Object> r = p.process(rec);
            for (String field : new String[] {"FIRED", "PLANNED"}) {
                if (r != null && r.containsKey(field)) {
                    r.put(field, "noon");
                    replaced.add(field);
                }
            }
            return r;
        });

        execute("plain", "j1", FIRED, PLANNED, () -> ran++);

        assertEquals(1, ran);
        assertNull(attr(onlySpan(), "job.schedule.delay"));
        assertEquals("the fault was injected", new HashSet<>(Arrays.asList("FIRED", "PLANNED")), replaced);
        assertTrue(samples(DELAY + "_count").isEmpty());
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
    }

    @Test
    public void aRunWithoutTimesIsCounted() {
        start();

        execute("plain", "j1", null, null, () -> ran++);

        assertEquals(1, ran);
        assertNull(attr(onlySpan(), "job.schedule.delay"));
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
    }
}
