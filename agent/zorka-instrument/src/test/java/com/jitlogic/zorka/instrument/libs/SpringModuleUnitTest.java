package com.jitlogic.zorka.instrument.libs;

import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code libs/spring} chooses by {@code spring.version}: 5 loads {@code libs/spring5}, anything else only warns. */
public class SpringModuleUnitTest {

    private final List<String> lines = new ArrayList<String>();
    private ZorkaTrapper previous;

    @Before
    public void captureLog() {
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                if ("libs/spring".equals(tag)) {
                    lines.add(level + " " + ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]));
                }
                if (previous != null) {
                    previous.trap(level, tag, msg, e, args);
                }
            }
        });
        lines.clear(); // the swap replays the lines the old trapper held, those of earlier tests included
    }

    @After
    public void restoreLog() {
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
    }

    private InstrumentFixture start(String version) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("libs/spring");
        if (version != null) {
            b.prop("spring.version", version);
        }
        return b.start();
    }

    @Test
    public void version5IsTheDefaultAndCreatesSpring5Module() {
        try (InstrumentFixture f = start(null)) {
            assertNotNull(f.module(Spring5Module.class));
            assertTrue(f.createdModules().toString(), f.createdModules().indexOf("libs/spring5")
                < f.createdModules().indexOf("libs/spring"));
            assertTrue(f.sdefs().containsKey("SPRING_WEB_INVOCABLE_HANDLER"));
            assertTrue(lines.toString(), lines.contains("INFO Configuring for Spring 5.x"));
            assertEquals(lines.toString(), 1, lines.size());
        }
    }

    @Test
    public void version5WithBlanksIsAccepted() {
        try (InstrumentFixture f = start(" 5 ")) {
            assertNotNull(f.module(Spring5Module.class));
        }
    }

    @Test
    public void otherVersionsWarnOnceAndRegisterNothing() {
        for (String v : new String[]{"3", "x", "6"}) {
            lines.clear();
            try (InstrumentFixture f = start(v)) {
                assertNull(v, f.module(Spring5Module.class));
                assertFalse(v, f.sdefs().containsKey("SPRING_WEB_INVOCABLE_HANDLER"));
                assertTrue(v, f.sdefs().isEmpty() || f.sdefs().keySet().stream().noneMatch(n -> n.startsWith("SPRING_")));
                assertEquals(lines.toString(), 1, lines.size());
                assertEquals("WARN spring.version=" + v + " not supported, Spring instrumentation disabled",
                    lines.get(0));
                assertEquals(0, f.configErrors());
            }
        }
    }
}
