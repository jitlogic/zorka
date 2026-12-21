package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Adding and removing tracer outputs (Module stop hooks remove what they added). */
public class TracerOutputsUnitTest {

    private static ZorkaSubmitter<SymbolicRecord> out() {
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return true;
            }
        };
    }

    @Test
    public void removeOutputRemovesOnlyThatOutput() {
        Tracer tracer = new LTracer(null, null, null);
        ZorkaSubmitter<SymbolicRecord> a = out(), b = out(), c = out();
        tracer.addOutput(a);
        tracer.addOutput(b);
        tracer.addOutput(c);
        List<ZorkaSubmitter<SymbolicRecord>> before = tracer.getOutputs();

        assertTrue(tracer.removeOutput(b));

        assertEquals(Arrays.asList(a, c), tracer.getOutputs());
        assertEquals("a list read before stays as it was", Arrays.asList(a, b, c), before);
    }

    @Test
    public void removeOutputMatchesByIdentityAndIgnoresUnknown() {
        Tracer tracer = new LTracer(null, null, null);
        ZorkaSubmitter<SymbolicRecord> a = out();
        tracer.addOutput(a);

        assertFalse(tracer.removeOutput(out()));
        assertFalse(tracer.removeOutput(null));
        assertEquals(Collections.singletonList(a), tracer.getOutputs());

        assertTrue(tracer.removeOutput(a));
        assertFalse("removing twice is harmless", tracer.removeOutput(a));
        assertTrue(tracer.getOutputs().isEmpty());
    }

    private static ZorkaSubmitter<SymbolicRecord> rejecting() {
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return false;
            }
        };
    }

    /** A record that one output rejected (full queue) is not submitted, whatever the other outputs (metric pushes) say. */
    @Test
    public void submitIsRejectedWhenAnyOutputRejects() {
        Tracer tracer = new LTracer(null, null, null);
        assertTrue("no output: nothing was rejected", tracer.submit(null));

        tracer.addOutput(out());
        assertTrue(tracer.submit(null));

        tracer.addOutput(rejecting());
        tracer.addOutput(out());
        assertFalse("an accepting output does not hide a rejecting one", tracer.submit(null));
    }
}
