/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.plugins.SilentBreakerSpyProcessor;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** {@link SilentBreakerSpyProcessor} swallows every failure, also when it cannot be printed. */
public class SilentBreakerSpyProcessorUnitTest extends ZorkaFixture {

    /**
     * Passes {@code record} through a breaker whose only processor throws {@code failure}.
     *
     * @param logLevel log level of the breaker, {@code null} for the default one
     * @return the breaker's "Dropping trace" lines
     */
    private List<String> drop(Map<String, Object> record, RuntimeException failure, Integer logLevel) {
        SpyProcessor breaker = new SilentBreakerSpyProcessor(new SpyProcessor[]{r -> {
            throw failure;
        }});

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        ZorkaTrapperLogger logger = (ZorkaTrapperLogger) LoggerFactory.getLogger(SilentBreakerSpyProcessor.class);
        int oldLevel = logger.getLogLevel();
        if (logLevel != null) {
            logger.setLogLevel(logLevel);
        }

        try {
            assertNull(breaker.process(record));

            List<String> lines = new ArrayList<String>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (SilentBreakerSpyProcessor.class.getSimpleName().equals(m.getTag())) {
                    lines.add(m.getMsg());
                }
            }
            return lines;
        } finally {
            logger.setLogLevel(oldLevel);
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    private List<String> dropHostile(Integer logLevel) {
        Map<String, Object> record = ZorkaUtil.map("E0", new GlueFixtures.Hostile());
        return drop(record, new GlueFixtures.Hostile(), logLevel);
    }

    @Test
    public void unprintableFailureIsSwallowed() {
        dropHostile(null);
    }

    @Test
    public void unprintableFailureIsSwallowedWithDebugLogging() {
        assertEquals(1, dropHostile(LocationAwareLogger.DEBUG_INT).size());
    }

    @Test
    public void unprintableFailureIsSwallowedWithTraceLogging() {
        assertEquals(1, dropHostile(LocationAwareLogger.TRACE_INT).size());
    }

    @Test
    public void printableFailureIsPrinted() {
        Map<String, Object> record = ZorkaUtil.map("E0", "plain");

        List<String> lines = drop(record, new RuntimeException("boom"), LocationAwareLogger.DEBUG_INT);

        assertEquals(1, lines.size());
        assertEquals("Dropping trace {E0=plain} due to exception thrown: boom", lines.get(0));
    }
}
