package com.jitlogic.zorka.instrument.apache;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The map of exchanges in a route: identity, bound and weak keys. */
public class CamelRouteRunsUnitTest {

    private final CamelRouteRuns runs = new CamelRouteRuns(2);

    /** Equal to every other one. */
    private static final class Same {
        @Override
        public boolean equals(Object o) {
            return o instanceof Same;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    @Test
    public void exchangesAreComparedByIdentity() {
        Same a = new Same();
        Same b = new Same();
        CamelRouteRuns.Run ra = runs.enter(a);

        assertSame(ra, runs.get(a));
        assertNull(runs.get(b));
        assertNotNull(runs.enter(b));
        assertSame(ra, runs.get(a));
    }

    @Test
    public void anExchangeInARouteGetsNoSecondRunUntilDropped() {
        Object e = new Object();
        CamelRouteRuns.Run first = runs.enter(e);
        assertNull(runs.enter(e));

        runs.drop(e, first);
        assertNull(runs.get(e));
        CamelRouteRuns.Run second = runs.enter(e);
        assertNotNull(second);

        runs.drop(e, first);
        assertSame("dropping an old run keeps the new one", second, runs.get(e));
    }

    @Test
    public void aFullMapGivesARunThatIsNotMapped() {
        Object a = new Object();
        Object b = new Object();
        Object c = new Object();
        CamelRouteRuns.Run ra = runs.enter(a);
        assertTrue(ra.mapped());
        assertTrue(runs.enter(b).mapped());

        CamelRouteRuns.Run rc = runs.enter(c);
        assertFalse(rc.mapped());
        assertNull(runs.get(c));

        runs.drop(c, rc);
        assertEquals(2, runs.size());
        runs.drop(a, ra);
        assertTrue(runs.enter(c).mapped());
    }

    @Test
    public void aCollectedExchangeMakesRoom() throws Exception {
        Object kept = new Object();
        runs.enter(kept);
        runs.enter(new Object());
        for (int i = 0; i < 100 && runs.size() > 1; i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertEquals(1, runs.size());
        assertNotNull(runs.get(kept));
    }

    @Test
    public void aNullExchangeHasNoRun() {
        assertNull(runs.enter(null));
        assertNull(runs.get(null));
        runs.drop(null, null);
        assertEquals(0, runs.size());
    }
}
