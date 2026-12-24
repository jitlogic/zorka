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

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.RankItem;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.*;

/**
 * The rank list after a fixed sequence of calls and trace ends. Each trace end hands over a table of its own: a penalty
 * lowers a rank to 0 at most within that table, never the ranks of other traces.
 */
@RunWith(Parameterized.class)
public class TunerRankListUnitTest extends ZorkaFixture {

    private static final long S = 1000000000L;

    private static final long LONG_CALL = 11000000L;

    /** Total ranks by method; calls of 11 ms cost 41 (11000000 >>> 18), errors 256. */
    private static final String RANKS =
            "m00=10 m01=19 m02=37 m03=10 m04=38 m05=10 m06=38 m07=28 m08=28 m09=19 m10=10 m11=19 m12=73 " +
            "m13=10 m14=37 m15=10 m16=73 m17=19 m18=28 m19=19 m20=55 m21=19 m22=37 m23=10 m24=37 m25=10 " +
            "m26=37 m27=19 m28=28 m29=19 m30=10 m31=19 m32=73 m33=10 m34=37 m35=10 m36=73 m37=19 m38=28 " +
            "m39=19 m40=10 m41=19 m42=37 m43=10 m44=37 m45=55 m46=37 m47=19 m48=28 m49=19 m50=10 m51=19 " +
            "m52=73 m53=10 m54=37 m55=10 m56=73 m57=19 m58=28 m59=19 m60=10 m61=19 m62=37 m63=10 m64=37 " +
            "m65=10 m66=37 m67=19 m68=28 m69=19 m70=55 m71=19 m72=73 m73=10 m74=37 m75=10 m76=73 m77=19 " +
            "m78=28 m79=19 m80=10 m81=19 m82=37 m83=10 m84=37 m85=10 m86=37 m87=19 m88=28 m89=19 m90=9 m91=18 " +
            "m92=72 m93=9 m94=36 m95=54 m96=72 m97=18 m98=27 m99=19 root=903";

    @Parameterized.Parameters(name = "qlen={0}")
    public static Collection<Object[]> data() {
        return Arrays.asList(new Object[][] { {"0"}, {null} });
    }

    private TraceHandler h;
    private TracerTuner tuner;
    private int traceId, root;
    private final int[] m = new int[100];
    private long clock = 100 * S; // later than one interval: the first trace end starts the interval

    /** @param qlen null for the default queue length (with the tuner thread) */
    public TunerRankListUnitTest(String qlen) {
        configProperties.setProperty("tracer.tuner", "yes");
        configProperties.setProperty("tracer.tuner.auto", "no");
        configProperties.setProperty("tracer.type", "local");
        if (qlen != null) configProperties.setProperty("tracer.tuner.qlen", qlen);
    }

    @Before
    public void setUpHandler() {
        tuner = agentInstance.getTracerTuner();
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return true;
            }
        });
        h = agentInstance.getTracer().getHandler();
        traceId = symbols.symbolId("HTTP");
        root = symbols.methodId("some.Class", "root", "()V");
        for (int i = 0; i < m.length; i++) {
            m[i] = symbols.methodId("some.Class", String.format("m%02d", i), "()V");
        }
        TraceHandler.setTuningEnabled(true);
    }

    private void begin() {
        h.traceEnter(root, clock += 1000);
        h.traceBegin(traceId, 1L, 0);
    }

    private void end() {
        h.traceReturn(clock += 100);
    }

    private void call(int i, long time) {
        h.traceEnter(m[i], clock += 100);
        h.traceReturn(clock += time);
    }

    private void shortTraces(int from, int to) {
        for (int t = from; t < to; t++) {
            begin();
            for (int k = 0; k <= t % 5; k++) call(t * (k + 1) % 100, 100);
            end();
        }
    }

    /** 904 traces: fewer than the shortest queue takes, so none is dropped however late the tuner thread runs. */
    @Test
    public void rankListOfAFixedSequence() throws Exception {
        shortTraces(0, 800);

        begin(); // more methods than the smallest table takes: it grows, and is recycled later
        for (int i = 0; i < 90; i++) call(i, 100);
        end();

        shortTraces(800, 850);

        begin();
        call(3, LONG_CALL);
        call(4, 100);
        end();

        begin();
        h.traceEnter(m[5], clock += 100);
        h.traceError(new RuntimeException("boom"), clock += 100);
        call(6, 100);
        end();

        shortTraces(850, 900);

        begin();
        for (int i = 0; i < 50; i++) call(7, 100);
        call(7, LONG_CALL);
        end();

        assertEquals("no cycle yet", 0, tuner.getLastCalls());

        clock += 31 * S; // over tracer.tuner.interval: this trace end starts the cycle
        begin();
        call(99, 100);
        end();

        long deadline = System.nanoTime() + 10 * S;
        while (tuner.getRankList().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5);

        Map<String, Integer> ranks = new TreeMap<String, Integer>();
        int last = Integer.MAX_VALUE;
        for (RankItem ri : tuner.getRankList()) {
            SymbolicMethod def = symbols.methodDef(ri.getMid());
            assertNull(ranks.put(symbols.symbolName(def.getMethodId()), (int) ri.getRank()));
            assertTrue("highest rank first", ri.getRank() <= last);
            last = (int) ri.getRank();
        }
        assertEquals(RANKS, ranks.toString().replaceAll("[{},]", ""));
        assertEquals(3751, tuner.getLastCalls());
    }
}
