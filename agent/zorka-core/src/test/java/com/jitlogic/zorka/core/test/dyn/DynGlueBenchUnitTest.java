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


package com.jitlogic.zorka.core.test.dyn;

import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Prints what a glued call costs next to a direct call. A plain loop, not a gate: the target is glue within 2x of a
 * direct call when the instance is held, which the output shows for whoever looks; the test asserts only that every
 * variant computes the same result.
 */
public class DynGlueBenchUnitTest {

    public static class Counter {
        public int inc(int x) {
            return x + 1;
        }
    }

    public interface Inc {
        int inc(int x);
    }

    private static final int WARMUP = 1000000;

    private static final int ITERATIONS = 10000000;

    private interface Variant {
        long run(int n);
    }

    private static long time(String name, Variant v, long expected, double[] nsOut, int slot) {
        v.run(WARMUP);
        long t0 = System.nanoTime();
        long sum = v.run(ITERATIONS);
        long t1 = System.nanoTime();
        double ns = (double) (t1 - t0) / ITERATIONS;
        nsOut[slot] = ns;
        System.out.printf("DynGlueBench %-22s %8.2f ns/call%n", name, ns);
        assertEquals(name, expected, sum);
        return sum;
    }

    @Test
    public void testGlueCostNextToDirectCall() {
        List<String> warnings = new ArrayList<String>();
        final DynImpl dyn = new DynImpl(warnings::add);
        final Counter counter = new Counter();
        final Inc held = dyn.as(Inc.class, counter);
        long direct = 0;
        for (int i = 0; i < ITERATIONS; i++) {
            direct += counter.inc(i);
        }
        double[] ns = new double[4];

        time("direct", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += counter.inc(i);
            }
            return s;
        }, direct, ns, 0);
        time("held glue", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += held.inc(i);
            }
            return s;
        }, direct, ns, 1);
        time("as + call", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += dyn.as(Inc.class, counter).inc(i);
            }
            return s;
        }, direct, ns, 2);
        time("dyn.call", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += (Integer) dyn.call(counter, "inc", i);
            }
            return s;
        }, direct, ns, 3);

        System.out.printf("DynGlueBench glue/direct ratio %.2f (target <= 2 for a held glue instance)%n", ns[1] / ns[0]);
        assertTrue(warnings.toString(), warnings.isEmpty());
    }
}
