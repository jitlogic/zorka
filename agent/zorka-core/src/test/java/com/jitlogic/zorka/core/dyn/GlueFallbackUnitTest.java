/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */


package com.jitlogic.zorka.core.dyn;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * The fallback of {@code Dyn.as} to the Proxy when the glue cannot be built. It sits in the package of
 * {@link DynImpl} because the seam that forces the failure ({@code GlueMaker}) is package-private.
 */
public class GlueFallbackUnitTest {

    public interface Named {
        String name();
    }

    /** Does not implement {@link Named}, so {@code as} has to glue it. */
    public static class Receiver {
        private final String name;

        public Receiver(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }
    }

    private final List<String> warnings = Collections.synchronizedList(new ArrayList<String>());

    private void assertFallsBackOnce(DynImpl dyn, String cause) {
        Receiver first = new Receiver("first");
        for (int i = 0; i < 3; i++) {
            Named n = dyn.as(Named.class, first);
            assertTrue(Proxy.isProxyClass(n.getClass()));
            assertEquals("first", n.name());
        }
        Named other = dyn.as(Named.class, new Receiver("second"));
        assertTrue(Proxy.isProxyClass(other.getClass()));
        assertEquals("second", other.name());

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("Cannot generate glue"));
        assertTrue(warnings.get(0), warnings.get(0).contains(cause));
    }

    @Test
    public void testFailingBuildFallsBackToProxyWithOneWarning() {
        assertFallsBackOnce(new DynImpl(warnings::add, (dyn, iface, receiver) -> {
            throw new IllegalStateException("forced");
        }), "forced");
    }

    @Test
    public void testLinkageErrorInBuildFallsBackToProxyWithOneWarning() {
        assertFallsBackOnce(new DynImpl(warnings::add, (dyn, iface, receiver) -> {
            throw new ClassFormatError("forced");
        }), "forced");
    }

    // ---- two threads build the glue of one class at the same time ----

    public interface Lacking {
        String missing();
    }

    private void assertOneWarningOfTwoBuilds(DynImpl.GlueMaker maker, String cause) throws Exception {
        final CyclicBarrier both = new CyclicBarrier(2);
        final DynImpl dyn = new DynImpl(warnings::add, (d, iface, receiver) -> {
            both.await(10, TimeUnit.SECONDS);
            return maker.build(d, iface, receiver);
        });
        Thread other = new Thread(() -> dyn.as(Lacking.class, new Receiver("other")));
        other.start();
        dyn.as(Lacking.class, new Receiver("this"));
        other.join();
        assertEquals(warnings.toString(), 1, warnings.size());
        // a barrier that timed out leaves one warning too, with another cause
        assertTrue(warnings.get(0), warnings.get(0).contains(cause));
    }

    @Test
    public void testMissingMethodIsReportedOnceByRacingBuilds() throws Exception {
        assertOneWarningOfTwoBuilds(GlueBuilder::build, "missing");
    }

    @Test
    public void testFailingBuildIsReportedOnceByRacingBuilds() throws Exception {
        assertOneWarningOfTwoBuilds((dyn, iface, receiver) -> {
            throw new IllegalStateException("forced");
        }, "forced");
    }
}
