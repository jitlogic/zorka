package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Default tracer exclusions of the agent (TracerModule, with tracer on and no user configuration): what the tracer
 * matches, as seen through the matcher set of the agent's tracer.
 */
public class TracerExclusionsUnitTest {

    private static boolean traced(InstrumentFixture f, String className, String methodName, String methodSig) {
        return f.agent().getTracer().getMatcherSet().methodMatch(className, null, null, null, 1,
                methodName, methodSig, null);
    }

    @Test
    public void defaultExclusionsSkipJdkProxiesAndGeneratedAccessors() {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("tracer").tracer(true).start()) {
            assertFalse("JDK 16+ proxy is traced", traced(f, "jdk.proxy2.$Proxy17", "invoke", "(Ljava/lang/Object;)V"));
            assertFalse("Generated reflection accessor is traced",
                    traced(f, "jdk.internal.reflect.GeneratedMethodAccessor5", "invoke", "(Ljava/lang/Object;)V"));
            assertTrue("Application class is not traced", traced(f, "com.example.Service", "invoke", "(Ljava/lang/Object;)V"));
        }
    }

    @Test
    public void configuredIncludeStillBringsBackJdkProxy() {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("tracer").tracer(true)
                .prop("tracer.include", "jdk.proxy2.**").start()) {
            assertTrue("User include does not win over default exclusion",
                    traced(f, "jdk.proxy2.$Proxy17", "invoke", "(Ljava/lang/Object;)V"));
        }
    }
}
