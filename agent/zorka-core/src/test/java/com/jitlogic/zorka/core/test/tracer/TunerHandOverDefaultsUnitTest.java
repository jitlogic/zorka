package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.getField;
import static org.junit.Assert.assertEquals;

/**
 * The default hand-over limits: a thread on which no trace ever ends and which makes a few thousand calls in 30 s
 * hands its ranks over, without any configuration.
 */
public class TunerHandOverDefaultsUnitTest extends ZorkaFixture {

    private static final long S = 1000000000L;

    private TraceHandler h;
    private TracerTuner tuner;
    private int mid;

    public TunerHandOverDefaultsUnitTest() {
        configProperties.setProperty("tracer.tuner", "yes");
        configProperties.setProperty("tracer.tuner.qlen", "0");
        configProperties.setProperty("tracer.type", "local");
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
        mid = symbols.methodId("some.Class", "someMethod", "()V");
        TraceHandler.setTuningEnabled(true);
    }

    private void call(long tstamp) {
        h.traceEnter(mid, tstamp);
        h.traceReturn(tstamp);
    }

    @Test
    public void moreThan1024CallsIn30SecondsAreHandedOver() throws Exception {
        for (int i = 0; i < 1025; i++) {
            call(S);
        }
        call(32 * S);

        assertEquals(1025L, (long) (Long) getField(tuner, "calls"));
    }
}
