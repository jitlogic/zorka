package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * {@code libs/spring5} has no Probe any more (RabbitMQ is Module {@code messaging/rabbit}); it keeps its obsolete
 * keys.
 */
public class Spring5ModuleSmokeUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules("libs/spring5");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static int obsoleteWarnings(LogCapture log, String key) {
        int n = 0;
        for (String l : log.lines(ZorkaLogLevel.WARN)) {
            if (l.contains("'" + key + "'") && l.contains("obsolete")) {
                n++;
            }
        }
        return n;
    }

    @Test
    public void obsoleteStatsMbeanKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            start("spring.stats.mbean", "zorka:type=ZorkaStats,name=Spring");
            assertEquals(1, obsoleteWarnings(log, "spring.stats.mbean"));
        }
    }

    @Test
    public void theModuleRegistersNoProbe() {
        start();
        assertTrue(fixture.sdefs().toString(), fixture.sdefs().isEmpty());
    }

    @Test
    public void springTraceAndSpringStatsAreObsoleteWithOneWarningEach() {
        try (LogCapture log = LogCapture.start()) {
            start("spring.trace", "no", "spring.stats", "no");
            assertEquals(1, obsoleteWarnings(log, "spring.trace"));
            assertEquals(1, obsoleteWarnings(log, "spring.stats"));
            assertTrue(fixture.sdefs().isEmpty());
        }
    }
}
