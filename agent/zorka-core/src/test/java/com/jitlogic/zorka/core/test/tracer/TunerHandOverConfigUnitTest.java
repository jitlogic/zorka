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
 * The limits of the hand-over of a thread on which no trace ever ends, set through agent configuration only: this test
 * must not call the static setters of {@link TraceHandler}.
 */
public class TunerHandOverConfigUnitTest extends ZorkaFixture {

    private static final long MS = 1000000L;

    private TraceHandler h;
    private TracerTuner tuner;
    private int mid;

    public TunerHandOverConfigUnitTest() {
        configProperties.setProperty("tracer.tuner", "yes");
        configProperties.setProperty("tracer.tuner.qlen", "0");
        configProperties.setProperty("tracer.type", "local");
        configProperties.setProperty("tracer.tuner.handover.interval", "100");
        configProperties.setProperty("tracer.tuner.handover.min.calls", "10");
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

    private long tunerCalls() throws Exception {
        return (Long) getField(tuner, "calls");
    }

    @Test
    public void moreCallsAndMoreTimeThanTheLimitsHandTheRanksOver() throws Exception {
        for (int i = 0; i < 20; i++) {
            call(MS);
        }
        call(200 * MS);

        assertEquals(20, tunerCalls());
    }

    @Test
    public void noHandOverWithinTheInterval() throws Exception {
        for (int i = 0; i < 100; i++) {
            call(MS);
        }
        call(100 * MS);

        assertEquals(0, tunerCalls());
    }

    @Test
    public void noHandOverWithTooFewCalls() throws Exception {
        for (int i = 0; i < 10; i++) {
            call(MS);
        }
        call(200 * MS);

        assertEquals(0, tunerCalls());
    }
}
