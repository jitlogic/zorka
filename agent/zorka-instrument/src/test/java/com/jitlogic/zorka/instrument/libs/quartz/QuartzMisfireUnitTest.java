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

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Misfires that a scheduler tells its listeners about, through a transformed fake of {@code SchedulerSignaler}. */
public class QuartzMisfireUnitTest extends QuartzTestBase {

    private int notified;

    @Test
    public void everyMisfireIsCountedByJobWithoutASpan() {
        start();

        misfire("j1", () -> notified++);
        misfire("j1", () -> notified++);

        assertEquals(2, notified);
        assertEquals(2, value(MISFIRES, "j1"), 0);
        assertTrue(spans().isEmpty());
    }

    @Test
    public void aMisfireOnTheThreadOfARunningJobIsCounted() {
        start();

        execute("plain", "j1", FIRED, PLANNED, () -> {
            misfire("j2", () -> notified++);
            return null;
        });

        assertEquals(1, notified);
        assertEquals(1, value(MISFIRES, "j2"), 0);
        assertEquals("j1", attr(onlySpan(), "job.name"));
    }

    @Test
    public void aMisfireOfATriggerWithoutAJobKeyHasNoJobName() {
        start();

        misfire(null, () -> notified++);

        assertEquals(1, notified);
        List<String> samples = samples(MISFIRES);
        assertEquals(samples.toString(), 1, samples.size());
        assertFalse(samples.toString(), samples.get(0).contains("job_name"));
        assertEquals(1, GaugeScrape.sample(samples, MISFIRES, "job_system=\"quartz\""), 0);
    }
}
