package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;

import static org.junit.Assert.assertEquals;

/** Module {@code libs/resilience4j} with {@code metrics}, over fakes of the limiters. */
public abstract class LimiterTestBase extends BreakerTestBase {

    static final String LIMITERS = "com.example.breakerapp.LimiterScenarios";

    protected Object limiter(String method, Object... args) {
        return app.call(LIMITERS, method, args);
    }

    /** The counter {@code <family>_calls_total} of one limiter and outcome after a collection cycle. */
    protected int decided(String family, String name, String outcome) {
        return (int) scrape.value(family + "_calls_total", family + "_name=\"" + name + "\"",
            family + "_outcome=\"" + outcome + "\"");
    }

    protected void assertDecided(String family, String name, int permitted, int rejected) {
        assertEquals("permitted rejected of " + name, permitted + " " + rejected,
            decided(family, name, "permitted") + " " + decided(family, name, "rejected"));
    }

    /** The gauge {@code <family>_available_permits} after a collection cycle. */
    protected double available(String family, String name) {
        return GaugeScrape.sample(scrape.collected(), family + "_available_permits",
            family + "_name=\"" + name + "\"");
    }
}
