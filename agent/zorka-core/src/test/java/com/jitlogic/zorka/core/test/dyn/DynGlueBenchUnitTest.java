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

import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Prints what a glued call costs next to a direct call, with the view held, made by {@code as} or by a handle. A plain loop, not a gate: the target is glue within 2x of a
 * direct call when the instance is held, which the output shows for whoever looks; the test asserts only that every
 * variant computes the same result.
 *
 * <p>Compare {@code as} and {@code view} by the eight-interface pair. The one-interface pair counts only when this test
 * runs alone in its JVM: after other tests have used the same call sites in Dyn, its ratio drops.</p>
 */
public class DynGlueBenchUnitTest {

    public static class Counter {
        public int inc(int x) {
            return x + 1;
        }
    }

    /** Another receiver class of {@link Inc}. */
    public static class OtherCounter {
        public int inc(int x) {
            return x + 1;
        }
    }

    public interface Inc {
        int inc(int x);
    }

    /** Eight views of one receiver: every call site in Dyn sees eight glue classes, as in an application with many Probes. */
    public interface IncA { int inc(int x); }
    public interface IncB { int inc(int x); }
    public interface IncC { int inc(int x); }
    public interface IncD { int inc(int x); }
    public interface IncE { int inc(int x); }
    public interface IncF { int inc(int x); }
    public interface IncG { int inc(int x); }
    public interface IncH { int inc(int x); }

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
        double[] ns = new double[9];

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

        final DynView<Inc> view = dyn.view(Inc.class);
        time("view + call", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += view.of(counter).inc(i);
            }
            return s;
        }, direct, ns, 4);
        final Object[] two = {counter, new OtherCounter()};
        time("as + call, 2 classes", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += dyn.as(Inc.class, two[i & 1]).inc(i);
            }
            return s;
        }, direct, ns, 5);
        time("view + call, 2 classes", n -> {
            long s = 0;
            for (int i = 0; i < n; i++) {
                s += view.of(two[i & 1]).inc(i);
            }
            return s;
        }, direct, ns, 6);

        final DynView<IncA> a = dyn.view(IncA.class);
        final DynView<IncB> b = dyn.view(IncB.class);
        final DynView<IncC> c = dyn.view(IncC.class);
        final DynView<IncD> d = dyn.view(IncD.class);
        final DynView<IncE> e = dyn.view(IncE.class);
        final DynView<IncF> f = dyn.view(IncF.class);
        final DynView<IncG> g = dyn.view(IncG.class);
        final DynView<IncH> h = dyn.view(IncH.class);
        time("as + call, 8 ifaces", n -> {
            long s = 0;
            for (int i = 0; i < n; i += 8) {
                s += dyn.as(IncA.class, counter).inc(i) + dyn.as(IncB.class, counter).inc(i + 1)
                    + dyn.as(IncC.class, counter).inc(i + 2) + dyn.as(IncD.class, counter).inc(i + 3)
                    + dyn.as(IncE.class, counter).inc(i + 4) + dyn.as(IncF.class, counter).inc(i + 5)
                    + dyn.as(IncG.class, counter).inc(i + 6) + dyn.as(IncH.class, counter).inc(i + 7);
            }
            return s;
        }, direct, ns, 7);
        time("view + call, 8 ifaces", n -> {
            long s = 0;
            for (int i = 0; i < n; i += 8) {
                s += a.of(counter).inc(i) + b.of(counter).inc(i + 1) + c.of(counter).inc(i + 2) + d.of(counter).inc(i + 3)
                    + e.of(counter).inc(i + 4) + f.of(counter).inc(i + 5) + g.of(counter).inc(i + 6) + h.of(counter).inc(i + 7);
            }
            return s;
        }, direct, ns, 8);

        System.out.printf("DynGlueBench as/view ratio, 8 ifaces %.2f (target >= 2)%n", ns[7] / ns[8]);
        System.out.printf("DynGlueBench as/view ratio, 1 iface %.2f (counts only when this test runs alone)%n", ns[2] / ns[4]);
        System.out.printf("DynGlueBench glue/direct ratio %.2f (target <= 2 for a held glue instance)%n", ns[1] / ns[0]);
        assertTrue(warnings.toString(), warnings.isEmpty());
    }
}
