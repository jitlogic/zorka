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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import org.junit.Test;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** Started and ready times and the ready flag, from Boot's run listeners. */
public class SpringLifecycleRunUnitTest extends SpringLifecycleTestBase {

    private static final String STARTED = "spring_application_started_time_seconds";
    private static final String READY_TIME = "spring_application_ready_time_seconds";
    private static final String READY = "spring_application_ready";

    private void assertGauges(Double started, Double readyTime, Double ready) {
        assertEquals(STARTED, started, value(STARTED));
        assertEquals(READY_TIME, readyTime, value(READY_TIME));
        assertEquals(READY, ready, value(READY));
    }

    @Test
    public void aRunShowsItsTimesAndWhetherItIsReady() {
        start();
        Object listeners = call("listeners", (Object) null);
        assertGauges(null, null, null);

        call("starting", listeners);
        assertGauges(null, null, 0.0);

        call("started", listeners, Duration.ofMillis(12_345));
        assertGauges(12.345, null, 0.0);

        call("ready", listeners, Duration.ofNanos(13_000_500_000L));
        assertGauges(12.345, 13.0005, 1.0);
        assertEquals(12.345, f.zabbix("spring.application.started.time.value"));
        assertEquals(13.0005, f.zabbix("spring.application.ready.time.value"));
        assertEquals(1.0, f.zabbix("spring.application.ready.value"));

        call("failed", listeners);
        assertGauges(12.345, 13.0005, 0.0);
        assertEquals(0.0, f.zabbix("spring.application.ready.value"));
    }

    @Test
    public void everythingWorksWithoutTheTracer() {
        start(false);

        call("run", Duration.ofSeconds(2), Duration.ofSeconds(3));
        assertGauges(2.0, 3.0, 1.0);
    }

    @Test
    public void aRunWithoutDurationsLeavesTheTimes() {
        start();
        call("run", null, null);
        assertGauges(null, null, 1.0);

        call("run", Duration.ofSeconds(2), Duration.ofSeconds(3));
        call("run", null, null);
        assertGauges(2.0, 3.0, 1.0);
    }

    @Test
    public void ofSeveralRunsTheLastCallWins() {
        start();
        call("run", Duration.ofSeconds(2), Duration.ofSeconds(3));
        call("run", Duration.ofSeconds(4), Duration.ofSeconds(5));
        assertGauges(4.0, 5.0, 1.0);

        call("starting", call("listeners", (Object) null));
        assertGauges(4.0, 5.0, 0.0);
    }

    /** Boot 4 calls {@code ready} then too, and publishes no {@code ApplicationReadyEvent}. */
    @Test
    public void aRunWhoseContextWasClosedIsNotReady() {
        start();
        Object listeners = call("listeners", (Object) null);
        call("starting", listeners);
        call("readyClosed", listeners, Duration.ofSeconds(3));

        assertGauges(null, null, 0.0);
    }

    /** Boot publishes {@code ApplicationReadyEvent}, then the context is closed and {@code ready} returns. */
    @Test
    public void aRunWhoseReadyListenerClosesTheContextIsNotRecorded() {
        start();
        call("runClosedByReadyListener", Duration.ofSeconds(3));

        assertGauges(null, null, 0.0);
    }

    /** Boot calls {@code failed} without listeners then, so the flag may not be set before they return. */
    @Test
    public void aRunWhoseReadyListenerThrowsIsNotReady() {
        start();
        IllegalStateException thrown = new IllegalStateException("listener");
        Object listeners = call("listeners", (Runnable) () -> {
            throw thrown;
        });
        call("starting", listeners);
        try {
            call("ready", listeners, Duration.ofSeconds(3));
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(thrown, e);
        }

        assertEquals(0.0, value(READY), 0);
        assertNull(value(READY_TIME));
    }
}
