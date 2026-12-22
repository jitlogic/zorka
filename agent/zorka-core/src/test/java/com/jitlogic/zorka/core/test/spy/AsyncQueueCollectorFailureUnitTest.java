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
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.plugins.AsyncQueueCollector;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** A record that fails must not end the thread of {@link AsyncQueueCollector}, whatever its values are. */
public class AsyncQueueCollectorFailureUnitTest extends ZorkaFixture {

    /** What the processor does with the bad record (the one with {@code E0}). */
    private static final UnaryOperator<Map<String, Object>> THROW_EXCEPTION = r -> {
        throw new RuntimeException("boom");
    };

    /** The line of a record that a processor failed on and that cannot be printed. */
    private static final String UNPRINTABLE_RECORD_ERROR = "Error transforming record: <ERR: ";

    /**
     * Submits a bad record, then a good one, and asserts that the good one is processed by the thread that got the
     * bad one.
     *
     * @param bad       record to fail; without {@code .CTX} it never reaches the processor
     * @param onBad     what the processor does with a record that has {@code E0}
     * @param logLevel  log level of the collector, {@code null} for the default one
     * @return the collector's error lines
     */
    private List<String> submit(Map<String, Object> bad, UnaryOperator<Map<String, Object>> onBad,
                                Integer logLevel) throws Exception {
        AtomicReference<Thread> badThread = new AtomicReference<Thread>();
        AtomicReference<Thread> goodThread = new AtomicReference<Thread>();
        CountDownLatch processed = new CountDownLatch(1);

        SpyDefinition sdef = spy.instance("x").onSubmit((SpyProcessor) r -> {
            if (r.get("E0") != null) {
                badThread.set(Thread.currentThread());
                return onBad.apply(r);
            }
            goodThread.set(Thread.currentThread());
            processed.countDown();
            return r;
        });
        SpyContext ctx = new SpyContext(sdef, "some.Class", "someMethod", "()V", 1);

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        ZorkaTrapperLogger logger = (ZorkaTrapperLogger) LoggerFactory.getLogger(AsyncQueueCollector.class);
        int oldLevel = logger.getLogLevel();
        if (logLevel != null) {
            logger.setLogLevel(logLevel);
        }

        AsyncQueueCollector col = new AsyncQueueCollector("E0");
        try {
            col.start();

            if (bad.containsKey(".CTX")) {
                bad.put(".CTX", ctx);
            }
            col.process(bad);
            col.process(ZorkaUtil.<String, Object>map(".CTX", ctx, ".STAGE", SpyLib.ON_SUBMIT, ".STAGES", 0));

            assertTrue("the record after the bad one was not processed", processed.await(2, TimeUnit.SECONDS));
            if (badThread.get() != null) {
                assertSame("collector thread", badThread.get(), goodThread.get());
            }

            List<String> errors = new ArrayList<String>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.ERROR
                        && AsyncQueueCollector.class.getSimpleName().equals(m.getTag())) {
                    errors.add(m.getMsg());
                }
            }
            return errors;
        } finally {
            col.stop();
            logger.setLogLevel(oldLevel);
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    /** A record with the given {@code E0}; its {@code .CTX} is filled in on submission. */
    private static Map<String, Object> record(Object e0) {
        return ZorkaUtil.map(".CTX", null, ".STAGE", SpyLib.ON_SUBMIT, ".STAGES", 0, "E0", e0);
    }

    private static Map<String, Object> hostileRecord() {
        return record(new GlueFixtures.Hostile());
    }

    /** Asserts that there is one error line and that it is the one with the given start. */
    private static void assertOneError(String start, List<String> errors) {
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.get(0), errors.get(0).startsWith(start));
    }

    @Test(timeout = 10000)
    public void failedUnprintableRecordGivesOneError() throws Exception {
        assertOneError(UNPRINTABLE_RECORD_ERROR, submit(hostileRecord(), THROW_EXCEPTION, null));
    }

    @Test(timeout = 10000)
    public void failedUnprintableRecordGivesOneErrorWithDebugLogging() throws Exception {
        assertOneError(UNPRINTABLE_RECORD_ERROR,
                submit(hostileRecord(), THROW_EXCEPTION, LocationAwareLogger.DEBUG_INT));
    }

    @Test(timeout = 10000)
    public void errorOfProcessorGivesOneError() throws Exception {
        assertOneError(UNPRINTABLE_RECORD_ERROR, submit(hostileRecord(), r -> {
            throw new StackOverflowError();
        }, null));
    }

    @Test(timeout = 10000)
    public void debugLoggingOfUnprintableRecordGivesNoError() throws Exception {
        assertEquals(0, submit(hostileRecord(), r -> r, LocationAwareLogger.DEBUG_INT).size());
    }

    @Test(timeout = 10000)
    public void recordFailingOutsideProcessorsGivesOneError() throws Exception {
        Map<String, Object> noContext = ZorkaUtil.map(".STAGE", SpyLib.ON_SUBMIT, ".STAGES", 0);
        assertOneError("Error processing collector record", submit(noContext, THROW_EXCEPTION, null));
    }

    @Test(timeout = 10000)
    public void printableRecordIsPrintedInTheErrorLine() throws Exception {
        List<String> errors = submit(record("plain"), THROW_EXCEPTION, null);

        assertEquals(1, errors.size());
        assertTrue(errors.get(0), errors.get(0).startsWith("Error transforming record: {"));
        assertTrue(errors.get(0), errors.get(0).contains("E0=plain"));
    }
}
