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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.spy.support.TestCollector;
import com.jitlogic.zorka.core.test.spy.support.TestSpyTransformer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import com.jitlogic.zorka.core.spy.DispatchingSubmitter;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpySubmitter;

import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static com.jitlogic.zorka.core.spy.SpyLib.*;


public class SubmissionDispatchUnitTest extends ZorkaFixture {

    private TestSpyTransformer engine;
    private SpySubmitter submitter;
    private TestCollector collector;


    @Before
    public void initEngine() {
        engine = new TestSpyTransformer(
            agentInstance.getSymbolRegistry(),
            agentInstance.getTracer(),
            agentInstance.getConfig(),
            agentInstance.getRetransformer());
        collector = new TestCollector();
        submitter = new DispatchingSubmitter(engine);
    }

    @Test
    public void testSubmitWithImmediateFlagAndCheckIfCollected() throws Exception {
        SpyDefinition sdef = engine.add(
                spy.instance("x").onEnter(spy.fetchTime("E0"))).onSubmit(collector);
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "com.TClass", "tMethod", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[]{1L});

        assertEquals(1, collector.size());
    }


    @Test
    public void testSubmitWithBufferAndFlush() throws Exception {
        SpyDefinition sdef = engine.add(spy.instrument("x").onSubmit(collector));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "Class", "method", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[]{1L});
        assertEquals(0, collector.size());

        submitter.submit(ON_RETURN, ctx.getId(), SF_FLUSH, new Object[]{2L});
        assertEquals(1, collector.size());
    }


    @Test
    public void testSubmitAndCheckOnCollectBuf() throws Exception {
        SpyDefinition sdef = engine.add(spy.instance("x").onEnter(collector));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "Class", "method", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[]{1L});

        assertEquals(1, collector.size());
        assertEquals(3, collector.get(0).size());
    }


    @Test
    public void testSubmitAndCheckSubmitBuffer() throws Exception {
        SpyDefinition sdef = engine.add(spy.instrument("x").onSubmit(collector));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "Class", "method", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[]{1L});
        submitter.submit(ON_RETURN, ctx.getId(), SF_FLUSH, new Object[]{2L});

        assertEquals(1, collector.size());

        Map<String, Object> sr = collector.get(0);

        assertEquals(6, sr.size());
    }


    @Test
    public void testExitOfCallWhoseEntryChainDroppedTheRecordDoesNotPopOuterFrame() throws Exception {
        SpyProcessor dropRecord = record -> null;
        SpyDefinition outer = engine.add(spy.instance("outer").onEnter(spy.fetchTime("E0")).onReturn(spy.fetchTime("R0"))
                .onSubmit(collector));
        SpyDefinition inner = engine.add(spy.instance("inner").onEnter(dropRecord).onReturn(spy.fetchTime("R0")));
        SpyContext octx = engine.lookup(new SpyContext(outer, "Class", "outer", "()V", 1));
        SpyContext ictx = engine.lookup(new SpyContext(inner, "Class", "inner", "()V", 1));

        submitter.submit(ON_ENTER, octx.getId(), SF_NONE, new Object[]{1L});
        submitter.submit(ON_ENTER, ictx.getId(), SF_NONE, null);
        submitter.submit(ON_RETURN, ictx.getId(), SF_FLUSH, new Object[]{2L});
        submitter.submit(ON_RETURN, octx.getId(), SF_FLUSH, new Object[]{3L});

        assertEquals(1, collector.size());
        assertEquals("outer record keeps what its entry fetched", 1L, collector.get(0).get("E0"));
        assertEquals(3L, collector.get(0).get("R0"));
    }


    private static SpyProcessor count(AtomicInteger counter) {
        return record -> {
            counter.incrementAndGet();
            return record;
        };
    }


    /** Runs entry/exit pairs of the given context. */
    private void pairs(SpyContext ctx, int times) {
        for (int i = 0; i < times; i++) {
            submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[0]);
            submitter.submit(ON_RETURN, ctx.getId(), SF_FLUSH, new Object[0]);
        }
    }


    @Test
    public void testExitReleasesTheGuardItsEntryRaisedWhenReloadChangedTheGuardMidCall() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        SpyDefinition d = engine.add(spy.instance("d").onEnter(count(new AtomicInteger())).guard("g2"));
        SpyDefinition other = engine.add(spy.instance("other").onEnter(count(runs)).guard("g2"));
        SpyContext dctx = engine.lookup(new SpyContext(d, "Class", "d", "()V", 1));
        SpyContext octx = engine.lookup(new SpyContext(other, "Class", "other", "()V", 1));

        submitter.submit(ON_ENTER, dctx.getId(), SF_NONE, new Object[0]);
        dctx.setSpyDefinition(spy.instance("d").onEnter(count(new AtomicInteger())));   // reload: guard removed
        submitter.submit(ON_RETURN, dctx.getId(), SF_FLUSH, new Object[0]);

        pairs(octx, 5);
        assertEquals("guard g2 released by the exit", 5, runs.get());
    }


    @Test
    public void testExitOfRemovedContextDropsItsFrameAndReleasesItsGuard() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        SpyDefinition d3 = engine.add(spy.instance("d3").onEnter(count(new AtomicInteger())).guard("g3"));
        SpyContext dctx = engine.lookup(new SpyContext(d3, "Class", "d3", "()V", 1));
        int oldId = dctx.getId();

        submitter.submit(ON_ENTER, oldId, SF_NONE, new Object[0]);
        engine.remove(d3);
        submitter.submit(ON_RETURN, oldId, SF_FLUSH, new Object[0]);

        SpyDefinition other = engine.add(spy.instance("other3").onEnter(count(runs)).guard("g3"));
        SpyContext octx = engine.lookup(new SpyContext(other, "Class", "other3", "()V", 1));
        pairs(octx, 5);
        assertEquals("orphaned frame dropped, guard g3 released", 5, runs.get());
    }


    @Test
    public void testRemovingOneDefinitionKeepsTheContextsOfAnother() throws Exception {
        AtomicInteger runsB = new AtomicInteger();
        SpyDefinition a = engine.add(spy.instance("a").onEnter(count(new AtomicInteger())));
        SpyDefinition b = engine.add(spy.instance("b").onEnter(count(runsB)));
        SpyContext actx = engine.lookup(new SpyContext(a, "Class", "a", "()V", 1));
        SpyContext bctx = engine.lookup(new SpyContext(b, "Class", "b", "()V", 1));

        engine.remove(a);

        assertNull("a's context is dropped", engine.getContext(actx.getId()));
        assertSame("b's context is kept by id", bctx, engine.getContext(bctx.getId()));
        assertSame("b's context is kept by instance", bctx,
                engine.lookup(new SpyContext(b, "Class", "b", "()V", 1)));

        pairs(bctx, 1);
        assertEquals("submit for b reaches b's processors", 1, runsB.get());
    }


    @Test
    public void testLookupAfterReplacingADefinitionFindsItsExistingContext() throws Exception {
        SpyDefinition a = engine.add(spy.instance("a").onEnter(count(new AtomicInteger())));
        SpyContext actx = engine.lookup(new SpyContext(a, "Class", "a", "()V", 1));

        SpyDefinition a2 = engine.add(spy.instance("a").onEnter(count(new AtomicInteger())));
        assertNotNull("same probes: replacement accepted", a2);

        SpyContext found = engine.lookup(new SpyContext(a2, "Class", "a", "()V", 1));
        assertSame("existing context is found under the new definition", actx, found);
        assertEquals(actx.getId(), found.getId());
        assertSame(a2, actx.getSpyDefinition());
    }


    /**
     * Submits a call whose entry chain has a processor that throws, followed by the collector, and asserts that the
     * chain went on and that there is one error line naming the processor and the stage, with the exception attached.
     *
     * @param e0 value fetched into the record
     * @return the error line
     */
    private String submitToThrowingProcessor(Object e0) {
        RuntimeException boom = new RuntimeException("boom");
        SpyProcessor thrower = new SpyProcessor() {
            @Override
            public Map<String, Object> process(Map<String, Object> record) {
                throw boom;
            }

            @Override
            public String toString() {
                return "ThrowingProcessor";
            }
        };
        SpyDefinition sdef = engine.add(spy.instance("x").onEnter(spy.fetchTime("E0"), thrower, collector));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "com.TClass", "tMethod", "()V", 1));

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        List<MemoryTrapper.TrapperMessage> errors = new ArrayList<MemoryTrapper.TrapperMessage>();
        try {
            submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[]{e0});

            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.ERROR
                        && DispatchingSubmitter.class.getSimpleName().equals(m.getTag())) {
                    errors.add(m);
                }
            }
        } finally {
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }

        assertEquals("the collector still gets the record", 1, collector.size());
        assertEquals(errors.toString(), 1, errors.size());

        String msg = errors.get(0).getMsg();
        assertTrue(msg, msg.contains("(on processor ThrowingProcessor, stage=" + ON_ENTER + ")"));
        assertSame(boom, errors.get(0).getE());
        return msg;
    }


    @Test
    public void testFailedProcessorGivesErrorWithRecordProcessorStageAndException() throws Exception {
        String msg = submitToThrowingProcessor("plain");

        assertTrue(msg, msg.startsWith("Error processing record {"));
        assertTrue(msg, msg.contains("E0=plain"));
    }


    @Test
    public void testFailedProcessorGivesErrorAlsoForUnprintableRecord() throws Exception {
        String msg = submitToThrowingProcessor(new GlueFixtures.Hostile());

        assertTrue(msg, msg.startsWith("Error processing record <ERR: "));
    }


    /** Keeps the map each processor call was given, as it was then. */
    private static final class Snapshots implements SpyProcessor {
        private final List<Map<String, Object>> seen = new ArrayList<Map<String, Object>>();
        private final List<Map<String, Object>> maps = new ArrayList<Map<String, Object>>();

        @Override
        public Map<String, Object> process(Map<String, Object> record) {
            maps.add(record);
            seen.add(new HashMap<String, Object>(record));
            return record;
        }
    }


    private static Map<String, Object> record(SpyContext ctx, int stage, int stages, Object... fields) {
        Map<String, Object> record = new HashMap<String, Object>();
        record.put(".CTX", ctx);
        record.put(".STAGE", stage);
        record.put(".STAGES", stages);
        for (int i = 0; i < fields.length; i += 2) {
            record.put((String) fields[i], fields[i + 1]);
        }
        return record;
    }


    private SpyContext context(Snapshots snapshots) {
        SpyDefinition sdef = engine.add(spy.instance("s")
                .onEnter(spy.fetchTime("E0"), snapshots)
                .onReturn(spy.fetchTime("R0"), snapshots)
                .onError(spy.fetchTime("X0"), snapshots)
                .onSubmit(snapshots));
        return engine.lookup(new SpyContext(sdef, "Class", "s", "()V", 1));
    }


    @Test
    public void testProcessorsOfEachStageSeeContextStageStagesAndProbeFields() {
        Snapshots s = new Snapshots();
        SpyContext ctx = context(s);
        int enter = 1 << ON_ENTER, ret = 1 << ON_RETURN, err = 1 << ON_ERROR, sub = 1 << ON_SUBMIT;

        submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[]{1L});
        submitter.submit(ON_RETURN, ctx.getId(), SF_FLUSH, new Object[]{2L});
        submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[]{3L});
        submitter.submit(ON_ERROR, ctx.getId(), SF_FLUSH, new Object[]{4L});
        submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[]{5L});

        List<Map<String, Object>> expected = new ArrayList<Map<String, Object>>();
        expected.add(record(ctx, ON_ENTER, enter, "E0", 1L));
        expected.add(record(ctx, ON_RETURN, enter | ret, "E0", 1L, "R0", 2L));
        expected.add(record(ctx, ON_SUBMIT, enter | ret | sub, "E0", 1L, "R0", 2L));
        expected.add(record(ctx, ON_ENTER, enter, "E0", 3L));
        expected.add(record(ctx, ON_ERROR, enter | err, "E0", 3L, "X0", 4L));
        expected.add(record(ctx, ON_SUBMIT, enter | err | sub, "E0", 3L, "X0", 4L));
        expected.add(record(ctx, ON_ENTER, enter, "E0", 5L));
        expected.add(record(ctx, ON_SUBMIT, enter | sub, "E0", 5L));
        assertEquals(expected, s.seen);

        assertSame("one map through a call", s.maps.get(0), s.maps.get(2));
        assertNotSame("a map per call", s.maps.get(0), s.maps.get(3));
        assertNotSame("a map per call", s.maps.get(3), s.maps.get(6));
        assertEquals(HashMap.class, s.maps.get(0).getClass());
    }


    @Test
    public void testErrorMarkOfAProcessorInStagesReachesOnSubmit() {
        Snapshots s = new Snapshots();
        SpyProcessor markError = record -> {
            record.put(".STAGES", ((Integer) record.get(".STAGES") | (1 << ON_ERROR)) & ~(1 << ON_RETURN));
            return record;
        };
        SpyDefinition sdef = engine.add(spy.instance("m").onReturn(markError).onSubmit(s));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "Class", "m", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_NONE, new Object[0]);
        submitter.submit(ON_RETURN, ctx.getId(), SF_FLUSH, new Object[0]);

        assertEquals((1 << ON_ENTER) | (1 << ON_ERROR) | (1 << ON_SUBMIT), s.seen.get(0).get(".STAGES"));
        assertEquals(ON_SUBMIT, s.seen.get(0).get(".STAGE"));
    }


    @Test
    public void testRecordTakesMoreFieldsThanItsContextHasProbes() {
        Snapshots s = new Snapshots();
        SpyProcessor many = record -> {
            for (int i = 0; i < 100; i++) {
                record.put("F" + i, i);
            }
            return record;
        };
        SpyDefinition sdef = engine.add(spy.instance("big").onEnter(many).onSubmit(s));
        SpyContext ctx = engine.lookup(new SpyContext(sdef, "Class", "big", "()V", 1));

        submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[0]);

        assertEquals(103, s.seen.get(0).size());
        assertEquals(99, s.seen.get(0).get("F99"));
    }


    @Test
    public void testManyNestedCallsWithGuardsAndDroppedRecordsUnwindInOrder() {
        SpyProcessor dropOdd = record -> ((Integer) record.get("N")) % 2 == 0 ? record : null;
        SpyDefinition plain = engine.add(spy.instance("plain").onEnter(spy.fetchArg("N", 0))
                .onReturn(spy.fetchArg("R", 0)).onSubmit(collector));
        SpyDefinition dropping = engine.add(spy.instance("dropping").onEnter(spy.fetchArg("N", 0), dropOdd)
                .onReturn(spy.fetchArg("R", 0)).onSubmit(collector));
        SpyDefinition guarded = engine.add(spy.instance("guarded").onEnter(spy.fetchArg("N", 0))
                .onReturn(spy.fetchArg("R", 0)).onSubmit(collector).guard("g-deep"));
        SpyContext[] ctxs = {
                engine.lookup(new SpyContext(plain, "Class", "plain", "()V", 1)),
                engine.lookup(new SpyContext(dropping, "Class", "dropping", "()V", 1)),
                engine.lookup(new SpyContext(guarded, "Class", "guarded", "()V", 1))};

        for (int round = 0; round < 2; round++) {
            int before = collector.size();
            for (int i = 0; i < 40; i++) {
                submitter.submit(ON_ENTER, ctxs[i % 3].getId(), SF_NONE, new Object[]{i});
            }
            for (int i = 39; i >= 0; i--) {
                submitter.submit(ON_RETURN, ctxs[i % 3].getId(), SF_FLUSH, new Object[]{100 + i});
            }

            // Kept: every plain call (i = 0, 3, ...), even dropping calls, and only the outermost guarded call (i = 2)
            List<Integer> expected = new ArrayList<Integer>();
            for (int i = 39; i >= 0; i--) {
                if (i % 3 == 0 || (i % 3 == 1 && i % 2 == 0) || i == 2) {
                    expected.add(i);
                }
            }
            List<Object> actual = new ArrayList<Object>();
            for (int k = before; k < collector.size(); k++) {
                Map<String, Object> r = collector.get(k);
                assertEquals(100 + (Integer) r.get("N"), r.get("R"));
                actual.add(r.get("N"));
            }
            assertEquals(expected, actual);
        }
    }


    @Test
    public void testCopiesOfADefinitionRunTheRightChain() {
        List<String> runs = new ArrayList<String>();
        SpyDefinition base = spy.instance("c").onEnter(named(runs, "enter")).onSubmit(named(runs, "submit"));
        SpyDefinition mapped = base.mapProcessors(p -> record -> {
            runs.add("mapped");
            return p.process(record);
        });
        SpyDefinition[] copies = {base, mapped, base.withFaults(new ModuleFaults("test", null)),
                base.withGroup("group", true), base.guard("g-copy")};
        String[] expected = {"enter,submit", "mapped,enter,mapped,submit", "enter,submit", "enter,submit",
                "enter,submit"};

        for (int i = 0; i < copies.length; i++) {
            SpyContext ctx = engine.lookup(new SpyContext(copies[i], "Class" + i, "c", "()V", 1));
            runs.clear();
            submitter.submit(ON_ENTER, ctx.getId(), SF_IMMEDIATE, new Object[0]);
            assertEquals("copy " + i, expected[i], String.join(",", runs));
        }
    }


    private static SpyProcessor named(List<String> runs, String name) {
        return record -> {
            runs.add(name);
            return record;
        };
    }


    // TODO test if SpyRecord marks stages properly

    // TODO test submission stages are marked by DispatchingSubmitter
}
