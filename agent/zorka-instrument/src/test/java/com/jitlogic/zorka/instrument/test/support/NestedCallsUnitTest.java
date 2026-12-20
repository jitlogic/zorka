package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@link NestedCalls}: the agent's re-entry guard decides which of the nested frames runs its processors. */
public class NestedCallsUnitTest {

    private final List<String> seen = new ArrayList<String>();

    private SpyProcessor mark(final String what) {
        return rec -> {
            seen.add(what + ":" + rec.get("A"));
            return rec;
        };
    }

    private InstrumentFixture fixture(String guard) {
        InstrumentFixture f = InstrumentFixture.builder().tracer(true).start();
        SpyLib spy = f.agent().getSpyLib();
        TracerLib tracer = f.agent().getTracerLib();
        for (String name : new String[]{"OUTER", "INNER"}) {
            com.jitlogic.zorka.api.SpyDefinition def = spy.instrument(name)
                .onEnter(spy.fetchArg("A", 1), tracer.begin("test", 0), tracer.attr("a", "A"), mark(name))
                .onReturn(spy.fetchRetVal("RET"), mark(name + "-ret"))
                .onError(spy.fetchError("ERR"), mark(name + "-err"))
                .include(spy.byMethod("com.example.fake." + name, "run"));
            spy.add(guard != null ? def.guard(guard) : def);
        }
        return f;
    }

    @Test
    public void sharedGuardRunsOnlyTheOuterChain() throws Throwable {
        try (InstrumentFixture f = fixture("g")) {
            final NestedCalls calls = new NestedCalls(f);
            Object ret = calls.call("OUTER", "com.example.fake.OUTER", "run", new Object[]{null, "o"},
                () -> calls.call("INNER", "com.example.fake.INNER", "run", new Object[]{null, "i"}, () -> "r"));

            assertEquals("r", ret);
            assertEquals("[OUTER:o, OUTER-ret:o]", seen.toString());
            assertEquals(1, calls.spans().size());
            assertEquals("OUTER", calls.spans().get(0).sdef);
            assertEquals("test", calls.spans().get(0).type);
            assertEquals("o", calls.spans().get(0).attrs.get("a"));

            // the guard is released: a later inner call alone runs
            calls.call("INNER", "com.example.fake.INNER", "run", new Object[]{null, "j"}, null);
            assertTrue(seen.contains("INNER:j"));
        }
    }

    @Test
    public void withoutGuardBothChainsRunAndErrorsPropagate() throws Throwable {
        try (InstrumentFixture f = fixture(null)) {
            final NestedCalls calls = new NestedCalls(f);
            try {
                calls.call("OUTER", "com.example.fake.OUTER", "run", new Object[]{null, "o"},
                    () -> calls.call("INNER", "com.example.fake.INNER", "run", new Object[]{null, "i"}, () -> {
                        throw new IllegalStateException("x");
                    }));
                fail("expected IllegalStateException");
            } catch (IllegalStateException e) {
                // expected
            }
            assertEquals("[OUTER:o, INNER:i, INNER-err:i, OUTER-err:o]", seen.toString());
            assertEquals(2, calls.spans().size());
            assertEquals("INNER", calls.spans().get(0).sdef);
            assertEquals("OUTER", calls.spans().get(1).sdef);
        }
    }
}
