package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** The switch of the Probe Group {@code resilience} for {@code libs/resilience4j} and {@code libs/hystrix}. */
public class Resilience4jModuleUnitTest extends BreakerTestBase {

    private static final String LIMITERS = "com.example.breakerapp.LimiterScenarios";

    @Test
    public void withTheGroupOffNothingIsRegisteredOrDeclared() throws Exception {
        start("modules", "libs/resilience4j,libs/hystrix,metrics", "resilience.instrument", "no");
        traced(() -> {
            Object breaker = call("breaker", "b", 1);
            call("transition", breaker, "open");
            call("transition", breaker, "reset");
            Object bulkhead = app.call(LIMITERS, "bulkhead", "bh", 1);
            app.call(LIMITERS, "tryAcquire", bulkhead);
            Object limiter = app.call(LIMITERS, "atomicRateLimiter", "rl", 1, false);
            app.call(LIMITERS, "permit", limiter);
            Object retry = call("retry", "r", false, (Runnable) () -> { });
            return call("retried", retry,
                (Callable<Object>) () -> call("protect", breaker, (Callable<Object>) () -> "done"));
        });

        assertEquals(describe(), 0, breakers().size());
        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "breaker_").toString());
        assertEquals("[]", GaugeScrape.containing(scrape.scrape(), "retry_").toString());
        assertEquals("[]", GaugeScrape.containing(scrape.scrape(), "bulkhead_").toString());
        assertEquals("[]", GaugeScrape.containing(scrape.scrape(), "ratelimiter_").toString());
        for (String id : new String[]{"libs/resilience4j", "libs/hystrix"}) {
            ModuleCatalog.Entry entry = BuiltinModules.catalog().entries().stream()
                .filter(e -> e.id().equals(id)).findFirst().get();
            for (String line : ModuleSnapshot.lines(f, entry)) {
                assertFalse(line, line.startsWith("sdef R4J_") || line.startsWith("sdef HYSTRIX_")
                    || line.startsWith("gaugeset breaker") || line.startsWith("gaugeset bulkhead")
                    || line.startsWith("gaugeset ratelimiter")
                    || line.startsWith("metric ") && (line.contains("retry") || line.contains("breaker")
                    || line.contains("bulkhead") || line.contains("ratelimiter")));
            }
        }
    }
}
