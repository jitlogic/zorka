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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes of {@code spring/lifecycle}: processors that throw or return null, and values of unexpected
 * types. Every call keeps its result or its exception. {@code FaultInjectionUnitTest} runs the chains on hostile
 * values.
 */
public class SpringLifecycleFaultUnitTest extends SpringLifecycleTestBase {

    /** The Probes whose faulty processors ran. */
    private final Set<String> faulted = new TreeSet<String>();

    /**
     * Registers every Probe of the Module again, with each of its processors replaced.
     *
     * @param entryToo false keeps the processors of the entry stage, so that records reach the later stages
     */
    private void startWithProcessors(boolean throwing, boolean entryToo) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("SPRING_")) {
                sdefs.add(sdef);
            }
        }
        assertEquals(6, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            SpyProcessor faulty = rec -> {
                faulted.add(sdef.getName());
                if (throwing) {
                    throw new IllegalStateException("injected fault");
                }
                return null;
            };
            spy.add(sdef.mapProcessors(
                p -> entryToo || !sdef.getProcessors(SpyLib.ON_ENTER).contains(p) ? faulty : p));
        }
    }

    private void assertCallsUnchanged() {
        Object listeners = call("listeners", (Object) null);
        call("starting", listeners);
        call("started", listeners, Duration.ofSeconds(1));
        call("ready", listeners, Duration.ofSeconds(2));
        call("failed", listeners);
        assertEquals("REFUSING_TRAFFIC", call("publish", "readiness", "REFUSING_TRAFFIC"));
        for (String kind : new String[]{"plain", "ping", "toggle", "cache", "mongo"}) {
            assertEquals(kind, "UP", call("check", call("indicator", kind), null));
        }
        Object indicator = call("indicator", "plain");
        call("outcome", indicator, (Object) null);
        assertNull(call("check", indicator, null));
        IllegalStateException thrown = new IllegalStateException("app");
        call("outcome", indicator, thrown);
        try {
            call("check", indicator, null);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(thrown, e);
        }
        assertEquals("[SPRING_AVAILABILITY, SPRING_HEALTH, SPRING_RUN_FAILED, SPRING_RUN_READY,"
            + " SPRING_RUN_STARTED, SPRING_RUN_STARTING]", faulted.toString());
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(true, true);
        assertCallsUnchanged();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(false, true);
        assertCallsUnchanged();
    }

    @Test
    public void exitProcessorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(true, false);
        assertCallsUnchanged();
    }

    @Test
    public void exitProcessorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(false, false);
        assertCallsUnchanged();
    }

    private void run(String sdef, String field, Object value, int... stages) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(field, value);
        rec.put("CONTRIBUTOR", "odd");
        f.run(sdef, rec, stages);
    }

    /** An event whose state is no enum. */
    public static final class OddEvent {
        public Object getState() {
            return "ACCEPTING_TRAFFIC";
        }
    }

    /** A health whose status has no code. */
    public static final class OddHealth {
        public Object getStatus() {
            return new Object();
        }
    }

    @Test
    public void unexpectedTypesShowNothing() {
        start();
        run("SPRING_RUN_STARTED", "TOOK", "5 s", SpyLib.ON_ENTER);
        run("SPRING_AVAILABILITY", "EVENT", null, SpyLib.ON_ENTER);
        run("SPRING_AVAILABILITY", "EVENT", new Object(), SpyLib.ON_ENTER);
        run("SPRING_AVAILABILITY", "EVENT", new OddEvent(), SpyLib.ON_ENTER);
        // the status is read where the check is submitted
        run("SPRING_HEALTH", "RET", new Object(), SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        run("SPRING_HEALTH", "RET", new OddHealth(), SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("null", call("publishNothing"));
        Object indicator = call("indicator", "ping");
        call("outcome", indicator, "no-status");
        assertNull(call("check", indicator, null));

        assertTrue(series("spring_application_started_time_seconds").isEmpty());
        assertTrue(series("spring_application_availability").isEmpty());
        assertTrue(series("spring_health_status").isEmpty());
        assertEquals(1.0, value("spring_health_check_duration_seconds_count",
            "spring_health_contributor=\"ping\""), 0);
    }
}
