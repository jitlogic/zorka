/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.test.bridge;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.bridge.ServiceFailures;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.management.ObjectName;
import java.util.Collections;

import static org.junit.Assert.*;

/** Failures of the services of the Bridge: all are counted, the first one of each registration is logged. */
public class ServiceFailuresUnitTest extends ZorkaFixture {

    private MetricLogCapture log;
    private long before;

    @Before
    public void startCapture() {
        log = new MetricLogCapture();
        before = counted();
    }

    @After
    public void stopCapture() {
        log.close();
    }

    private static long counted() {
        return AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS);
    }

    @Test
    public void theFirstFailureIsLoggedWithItsStackTraceAndAllAreCounted() {
        ServiceFailures failures = new ServiceFailures("spans");
        Throwable first = new NoSuchMethodError("begin");

        failures.failed(first);
        failures.failed(new IllegalStateException("second"));
        failures.failed(new IllegalStateException("third"));

        assertEquals(3, counted() - before);
        assertEquals(Collections.singletonList("WARN The service spans failed: java.lang.NoSuchMethodError: begin."
                + " Further failures are only counted (BridgeErrors)."), log.lines(ZorkaLogLevel.WARN, ""));
        assertEquals(Collections.singletonList(first), log.thrown(ZorkaLogLevel.WARN, ""));
    }

    @Test
    public void eachRegistrationHasAFirstFailureOfItsOwn() {
        new ServiceFailures("metrics").failed(new IllegalStateException("one"));
        new ServiceFailures("metrics").failed(new IllegalStateException("two"));

        assertEquals(2, log.lines(ZorkaLogLevel.WARN, "The service metrics failed: ").size());
    }

    @Test
    public void afterTheEndNothingIsLoggedOrCounted() {
        ServiceFailures failures = new ServiceFailures("traces");
        assertFalse(failures.isClosed());

        failures.close();
        failures.failed(new IllegalStateException("late"));

        assertTrue(failures.isClosed());
        assertEquals(0, counted() - before);
        assertEquals(Collections.emptyList(), log.lines(ZorkaLogLevel.WARN, ""));
    }

    @Test
    public void anExceptionThatCannotBeReadDoesNoHarm() {
        class Hostile extends RuntimeException {
            @Override
            public String getMessage() {
                throw new IllegalStateException("message");
            }

            @Override
            public String toString() {
                throw new StackOverflowError("text");
            }
        }

        new ServiceFailures("spans").failed(new Hostile());

        assertEquals(1, counted() - before);
        assertEquals(1, log.lines(ZorkaLogLevel.WARN, "The service spans failed: " + Hostile.class.getName()).size());
    }

    @Test
    public void theDiagnosticsMBeanShowsTheCounter() throws Exception {
        MBeanServer mbs = MBeanServerFactory.newMBeanServer();
        mBeanServerRegistry.register("java", mbs, null);
        ObjectName diagnostics = new ObjectName("zorka:type=ZorkaStats,name=Diagnostic");
        long shown = (Long) mbs.getAttribute(diagnostics, "BridgeErrors");

        new ServiceFailures("spans").failed(new IllegalStateException());

        assertEquals(shown + 1, mbs.getAttribute(diagnostics, "BridgeErrors"));
    }
}
