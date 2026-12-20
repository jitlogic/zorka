package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Module {@code jvm} traces no HTTP client: {@code HttpURLConnection} is Module {@code http/jdk-client}. */
public class JvmModuleSmokeUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    @Test
    public void jvmRegistersNoHttpClientProbeAndLoadsNoHttpModule() {
        fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jvm").start();

        assertFalse(fixture.sdefs().containsKey("SUN_HTTP_CLIENT_CONNECT"));
        for (String name : fixture.sdefs().keySet()) {
            assertFalse(name, name.startsWith("JDK_HUC") || name.startsWith("JDK_HTTP_CLIENT"));
        }
        assertFalse("jvm does not load http", fixture.createdModules().contains("http"));
        assertTrue(fixture.createdModules().contains("jvm"));
    }
}
