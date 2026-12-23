package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class HibernateFlushUnitTest extends JpaTestBase {

    private static final String SCENARIOS = "com.example.jpaapp.HibernateScenarios";
    private static final String COUNT = "hibernate_flush_duration_seconds_count";

    private static final Map<String, Object> NONE = Collections.<String, Object>emptyMap();

    private void flush(String name, Map<String, Object> properties, RuntimeException failure) {
        app.call(SCENARIOS, "flush", name, properties, failure);
    }

    private static Map<String, Object> unitName(String name) {
        return Collections.<String, Object>singletonMap("hibernate.persistenceUnitName", name);
    }

    private static String unit(String name) {
        return "jpa_persistence_unit_name=\"" + name + "\"";
    }

    @Test
    public void theUnitIsTheFactorysNameElseItsProperty() {
        start();
        flush("orders", unitName("ignored"), null);
        flush(null, unitName("default"), null);
        flush(null, unitName("default"), null);

        assertEquals(1, value(COUNT, unit("orders")), 0);
        assertEquals(2, value(COUNT, unit("default")), 0);
        assertEquals(2L, ((Number) f.zabbix("hibernate.flush.calls[default]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void aFactoryWithoutAUnitNameHasNoLabel() {
        start();
        flush(null, NONE, null);

        // a series without any label has no braces
        assertEquals(1, GaugeScrape.containing(collected(), COUNT + " 1").size());
        assertEquals(0, GaugeScrape.containing(collected(), "jpa_persistence_unit_name").size());
    }

    @Test
    public void aFailedFlushRecordsItsErrorType() {
        start();
        IllegalStateException failure = new IllegalStateException("application");
        try {
            flush("orders", NONE, failure);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertEquals(1, value(COUNT, unit("orders"), "error_type=\"java.lang.IllegalStateException\""), 0);
    }

    @Test
    public void flushesAreTimedWithTracingOff() {
        startWithoutTracing();
        flush("orders", NONE, null);
        assertEquals(1, value(COUNT, unit("orders")), 0);
        assertEquals(java.util.Arrays.asList("HIBERNATE_FLUSH", "JPA_LOCK_OPTIMISTIC", "JPA_LOCK_PESSIMISTIC",
            "JPA_LOCK_TIMEOUT"), probes());
    }
}
