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
package com.jitlogic.zorka.instrument.logging;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Whatever the Module's processors do and whatever they meet, the application's dispatch calls its appenders as
 * before, and no series appears under a label that is no level.
 */
public class LoggingFaultUnitTest extends LoggingTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    /** Registers both Probes again, with each of their processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> wrap) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        for (String name : new String[]{"LOGBACK_EVENTS", "LOG4J2_EVENTS"}) {
            SpyDefinition sdef = f.sdefs().get(name);
            SpyDefinition wrapped = spy.instance(name)
                .onEnter(wrapped(sdef, SpyLib.ON_ENTER, wrap))
                .onReturn(wrapped(sdef, SpyLib.ON_RETURN, wrap))
                .onError(wrapped(sdef, SpyLib.ON_ERROR, wrap))
                .onSubmit(wrapped(sdef, SpyLib.ON_SUBMIT, wrap))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0]));
            spy.add(wrapped.guard(sdef.getGuard()));
        }
    }

    private static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, Function<SpyProcessor, SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    /** Two events of each backend: each returns normally and reaches its appender. */
    private void assertCallsUnchanged() {
        Object logger = logger();
        Object config = config();
        int before = appended.get();

        call("logback", logger, "ERROR");
        call("logback", logger, "INFO");
        call("log4j", config, "ERROR");
        call("log4jAs", config, "INFO", null);

        assertEquals(before + 4, appended.get());
    }

    private void assertNothingCounted() {
        assertTrue(collected().toString(), GaugeScrape.containing(collected(), "logging_events_total{").isEmpty());
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(p -> rec -> {
            faults.incrementAndGet();
            throw new IllegalStateException("injected fault");
        });

        assertCallsUnchanged();

        assertTrue(faults.get() > 0);
        assertNothingCounted();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(p -> rec -> {
            faults.incrementAndGet();
            return null;
        });

        assertCallsUnchanged();

        assertTrue(faults.get() > 0);
        assertNothingCounted();
    }

    @Test
    public void anEventWithoutALevelIsNotCounted() {
        start();
        Object logger = logger();
        Object config = config();

        call("logbackWithoutLevel", logger);
        call("log4jWithoutLevel", config);
        call("logbackLevel", logger, null);
        call("log4jLevel", config, null);

        assertEquals(4, appended.get());
        assertNothingCounted();
    }

    @Test
    public void aLevelOfAForeignClassIsNotCounted() {
        start();
        Object logger = logger();
        Object config = config();
        Object named = new Object() {
            @Override
            public String toString() {
                return "NOTICE";
            }

            public Object getStandardLevel() {
                return "ERROR";
            }
        };
        Object hostile = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("toString");
            }

            public Object getStandardLevel() {
                throw new IllegalStateException("getStandardLevel");
            }
        };

        for (Object level : new Object[]{named, hostile, new Object()}) {
            call("logbackLevel", logger, level);
            call("log4jLevel", config, level);
        }

        assertEquals(6, appended.get());
        assertNothingCounted();
    }

    @Test
    public void aPredicateThatIsNoEnumIsNotCounted() {
        startWithProcessors(p -> rec -> {
            faults.incrementAndGet();
            if (rec.containsKey(LoggingModule.F_PREDICATE)) {
                rec.put(LoggingModule.F_PREDICATE, "ALL");
            }
            return p.process(rec);
        });
        Object config = config();

        call("log4j", config, "ERROR");

        assertTrue(faults.get() > 0);
        assertEquals(1, appended.get());
        assertNothingCounted();
    }
}
