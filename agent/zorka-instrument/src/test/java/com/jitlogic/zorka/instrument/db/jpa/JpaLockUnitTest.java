package com.jitlogic.zorka.instrument.db.jpa;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class JpaLockUnitTest extends JpaTestBase {

    private static final String[] KINDS = {"optimistic", "pessimistic", "timeout"};

    private double failures(String kind) {
        return value("jpa_lock_failures_total", "jpa_lock_failure_kind=\"" + kind + "\"");
    }

    private Object raise(String ns, String kind, int constructor, Throwable cause) {
        return call("lockException", ns, kind, constructor, cause);
    }

    @Test
    public void everyConstructorOfBothNamespacesCountsOneFailureOfItsKind() {
        start();
        int expected = 0;
        for (String ns : new String[]{"jakarta", "javax"}) {
            for (int constructor = 0; constructor < 6; constructor++) {
                expected++;
                for (String kind : KINDS) {
                    raise(ns, kind, constructor, new RuntimeException("cause"));
                    assertEquals(ns + " " + kind + " " + constructor, expected, failures(kind), 0);
                }
            }
        }
        assertEquals(12L, ((Number) f.zabbix("jpa.lock.failures.count[timeout]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void exceptionsOverOneCauseCountOnce() {
        start();
        Throwable cause = new RuntimeException("stale");
        raise("jakarta", "optimistic", 2, cause);
        raise("jakarta", "optimistic", 2, cause);
        raise("javax", "optimistic", 3, cause);
        assertEquals(1, failures("optimistic"), 0);
        raise("jakarta", "optimistic", 2, new RuntimeException("stale"));
        assertEquals(2, failures("optimistic"), 0);
    }

    @Test
    public void exceptionsWithoutCauseAlwaysCount() {
        start();
        raise("jakarta", "pessimistic", 2, null);
        raise("jakarta", "pessimistic", 2, null);
        assertEquals(2, failures("pessimistic"), 0);
    }

    @Test
    public void aSubclassCountsOnce() {
        start();
        call("applicationLockException", new RuntimeException("cause"), false);
        assertEquals(1, failures("optimistic"), 0);
    }

    @Test
    public void aThrowingGetCauseCountsAndHarmsNothing() {
        start();
        Object exception = call("applicationLockException", new RuntimeException("cause"), true);
        assertEquals("jakarta.persistence.OptimisticLockException",
            exception.getClass().getSuperclass().getName());
        assertEquals(1, failures("optimistic"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void lockFailuresAreCountedWithTracingOff() {
        startWithoutTracing();
        raise("jakarta", "timeout", 0, null);
        assertEquals(1, failures("timeout"), 0);
    }
}
