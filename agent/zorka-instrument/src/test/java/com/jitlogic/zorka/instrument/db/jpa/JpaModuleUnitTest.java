package com.jitlogic.zorka.instrument.db.jpa;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class JpaModuleUnitTest extends JpaTestBase {

    @Test
    public void withoutTracingOnlyTheMetricProbesAreRegistered() {
        startWithoutTracing();
        assertEquals(Arrays.asList("HIBERNATE_FLUSH", "JPA_LOCK_OPTIMISTIC", "JPA_LOCK_PESSIMISTIC",
            "JPA_LOCK_TIMEOUT"), probes());
    }
}
