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
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code libs/spring} always creates {@code libs/spring5}; {@code spring.version} is obsolete: set to anything (blank
 * too), it only draws one warning.
 */
public class SpringModuleUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private ZorkaTrapper previous;

    @Before
    public void captureLog() {
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                String text = ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]);
                if (level == ZorkaLogLevel.WARN && text.contains("spring.version")) {
                    warnings.add(text);
                }
                if (previous != null) {
                    previous.trap(level, tag, msg, e, args);
                }
            }
        });
        warnings.clear(); // the swap replays the lines the old trapper held, those of earlier tests included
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

    private Set<String> sdefNames(String version) {
        try (InstrumentFixture f = start(version)) {
            assertNotNull(version, f.module(Spring5Module.class));
            assertTrue(f.createdModules().toString(), f.createdModules().indexOf("libs/spring5")
                < f.createdModules().indexOf("libs/spring"));
            assertEquals(version, 0, f.configErrors());
            return new TreeSet<String>(f.sdefs().keySet());
        }
    }

    @Test
    public void unsetKeyCreatesSpring5ModuleWithoutWarning() {
        Set<String> names = sdefNames(null);

        assertTrue(names.toString(), names.contains("SPRING_WEB_INVOCABLE_HANDLER"));
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    @Test
    public void anyValueOfTheObsoleteKeyWarnsOnceAndChangesNothing() {
        Set<String> unset = sdefNames(null);

        for (String v : new String[]{"3", "5", "x", "", "  "}) {
            warnings.clear();
            assertEquals("spring.version='" + v + "'", unset, sdefNames(v));
            assertEquals("spring.version='" + v + "': " + warnings, 1, warnings.size());
            assertEquals("Configuration key 'spring.version' is obsolete and ignored: "
                + "Spring 5, 6 and 7 hooks are always registered", warnings.get(0));
        }
    }
}
