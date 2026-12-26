package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.output.DTraceOutput;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.TraceTransport;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Two outputs to zico behind one tracer: what they share in the marker of a Span, and what each has for itself. */
public class TwoTraceOutputsUnitTest {

    private static final long MS = 1000000L;

    private static final TraceTransport.Answer STORED = new TraceTransport.Answer(TraceTransport.Result.STORED, false);
    private static final TraceTransport.Answer REFUSED = new TraceTransport.Answer(TraceTransport.Result.FAILED, true);

    private final SymbolRegistry symbols = new SymbolRegistry();
    private final int root = symbols.symbolId("ROOT"), nested = symbols.symbolId("NESTED"),
            brief = symbols.symbolId("BRIEF");
    private final int method = symbols.methodId("com.example.Orders", "call", "()V");

    private final LTracer tracer = new LTracer(null, null, null);
    private final LTraceHandler thread = new LTraceHandler(tracer, symbols, null);
    private final List<LTraceOutput> outputs = new ArrayList<LTraceOutput>();

    /** One Span as a block has it. */
    private static final class Span {
        int type, flags;
        long id;
    }

    /** One {@code trc} block. */
    private static final class Block implements TraceDataProcessor {
        final long traceId1, traceId2;
        /** By their beginning. */
        final List<Span> spans = new ArrayList<Span>();
        private final Deque<Span> open = new ArrayDeque<Span>();

        Block(long traceId1, long traceId2, byte[] body) {
            this.traceId1 = traceId1;
            this.traceId2 = traceId2;
            new TraceDataReader(new CborDataReader(body), this).run();
        }

        Span span(int type) {
            for (Span span : spans) {
                if (span.type == type) {
                    return span;
                }
            }
            throw new AssertionError("no Span of type " + type);
        }

        public void traceStart(int pos, long tstart, int methodId) { open.push(new Span()); }
        public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {
            open.peek().type = ttypeId;
            open.peek().id = spanId;
            spans.add(open.peek());
        }
        public void traceEnd(int pos, long tstop, long calls, int flags) { open.pop().flags = flags; }
        public void stringRef(int symbolId, String symbol) { }
        public void methodRef(int symbolId, int classId, int methodId, int signatureId) { }
        public void traceAttr(int attrId, Object attrVal) { }
        public void traceAttr(int ttypeId, int attrId, Object attrVal) { }
        public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                              Map<Integer, Object> attrs) { }
        public void exceptionRef(long excId) { }
    }

    /** Keeps every trace block, and answers with the script, then with STORED. */
    private static class Zico implements TraceTransport {
        final List<Block> blocks = new CopyOnWriteArrayList<Block>();
        final Queue<Answer> script = new ConcurrentLinkedQueue<Answer>();

        Zico(Answer... script) {
            this.script.addAll(Arrays.asList(script));
        }

        @Override
        public Answer send(int kind, String sessionId, long traceId1, long traceId2, boolean reset, byte[] body,
                           int length, boolean sessionMayExpire) {
            if (kind == AGD) {
                return STORED;
            }
            blocks.add(new Block(traceId1, traceId2, body));
            Answer answer = script.poll();
            return answer != null ? answer : STORED;
        }

        Block last() {
            return blocks.get(blocks.size() - 1);
        }
    }

    /** Takes data only while it is switched on; {@code mayWait} false: it does not tell that. */
    private static final class SwitchedZico extends Zico {
        private final boolean mayWait;
        private final List<Runnable> wakes = new CopyOnWriteArrayList<Runnable>();
        private volatile boolean on;

        SwitchedZico(boolean mayWait) {
            this.mayWait = mayWait;
        }

        void turnOn() {
            on = true;
            for (Runnable wake : wakes) {
                wake.run();
            }
        }

        @Override
        public boolean mayWait() {
            return mayWait;
        }

        @Override
        public boolean canTake() {
            return on;
        }

        @Override
        public void onChange(Runnable wake) {
            wakes.add(wake);
        }
    }

    /** Adds an output to the tracer; with {@code qlen} 0 it sends on the caller's thread. */
    private LTraceOutput output(TraceTransport zico, int which, int qlen, int retries) {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", String.valueOf(qlen));
        conf.put("http.retries", String.valueOf(retries));
        conf.put("http.retry.time", "1");
        LTraceOutput output = new LTraceOutput(new ZorkaConfig(new Properties()), conf, symbols, zico);
        output.setOutput(which);
        outputs.add(output);
        tracer.addOutput(output);
        return output;
    }

    @After
    public void stop() {
        for (LTraceOutput output : outputs) {
            output.shutdown();
        }
    }

    private void begin(int type, long ms, long minimumMs) {
        thread.traceEnter(method, ms * MS);
        thread.traceBegin(type, 1L, TraceMarker.DROP_INTERIM);
        thread.setMinimumTraceTime(minimumMs * MS);
    }

    private void end(long ms) {
        thread.traceReturn(ms * MS);
    }

    /** Begins a Span and, inside it, runs one that is sent on its own and one too short for it. */
    private void beginRootWithNestedSpans() {
        begin(root, 10, 0);
        begin(nested, 11, 0);
        end(20);
        begin(brief, 21, 500);
        end(22);
    }

    private static boolean marked(Zico zico, int type) {
        return (zico.last().span(type).flags & TraceMarker.SENT_MARK) != 0;
    }

    /** The marks of the nested Span in the last chunk of each, which is that of the Span around it. */
    private void assertOnlyLostHere(Zico lossy, Zico other) {
        assertTrue(marked(lossy, root) && marked(other, root));
        assertFalse("the output that lost it", marked(lossy, nested));
        assertTrue("the other output", marked(other, nested));
    }

    private void nestedSpanRefusedByZico(int lossyOutput, int otherOutput) {
        Zico lossy = new Zico(REFUSED), other = new Zico();
        output(lossy, lossyOutput, 0, 0);
        output(other, otherOutput, 0, 0);

        beginRootWithNestedSpans();
        end(40);

        assertOnlyLostHere(lossy, other);
    }

    @Test
    public void aSpanThatTheExternalZicoRefusedIsUnmarkedOnlyThere() {
        nestedSpanRefusedByZico(TraceMarker.EXTERNAL, TraceMarker.EMBEDDED);
    }

    @Test
    public void aSpanThatTheEmbeddedZicoRefusedIsUnmarkedOnlyThere() {
        nestedSpanRefusedByZico(TraceMarker.EMBEDDED, TraceMarker.EXTERNAL);
    }

    private void nestedSpanLostByAFullQueue(int lossyOutput, int otherOutput) {
        Zico lossy = new Zico(), other = new Zico();
        LTraceOutput full = output(lossy, lossyOutput, 1, 0);
        output(other, otherOutput, 0, 0);
        assertTrue(full.submit(checker -> { }));    // a record without a Span

        beginRootWithNestedSpans();
        full.start();
        full.drain(10000);
        end(40);
        full.drain(10000);

        assertEquals("the nested Span got no chunk", 1, lossy.blocks.size());
        assertOnlyLostHere(lossy, other);
    }

    @Test(timeout = 30000)
    public void aSpanLostByTheFullQueueOfTheExternalOutputIsUnmarkedOnlyThere() {
        nestedSpanLostByAFullQueue(TraceMarker.EXTERNAL, TraceMarker.EMBEDDED);
    }

    @Test(timeout = 30000)
    public void aSpanLostByTheFullQueueOfTheEmbeddedOutputIsUnmarkedOnlyThere() {
        nestedSpanLostByAFullQueue(TraceMarker.EMBEDDED, TraceMarker.EXTERNAL);
    }

    /** Keeps the records that the tracer submits. */
    private List<TraceRecord> submitted() {
        List<TraceRecord> records = new ArrayList<TraceRecord>();
        tracer.addOutput(record -> records.add((TraceRecord) record));
        return records;
    }

    /** All ids that zico got, by trace block; an attempt with the ids of the one before is not listed again. */
    private Set<String> ids(Zico zico) {
        Set<String> ids = new LinkedHashSet<String>();
        for (Block block : zico.blocks) {
            StringBuilder sb = new StringBuilder();
            sb.append(block.traceId1).append(' ').append(block.traceId2);
            for (Span span : block.spans) {
                sb.append(' ').append(symbols.symbolName(span.type)).append('=').append(span.id);
            }
            ids.add(sb.toString());
        }
        return ids;
    }

    private LTraceOutput sharing(Zico zico, int which, int qlen, int retries) {
        LTraceOutput output = output(zico, which, qlen, retries);
        output.setSharedIds(true);
        return output;
    }

    private void assertSameIds(Zico external, Zico embedded) {
        Set<String> ids = ids(external);
        assertEquals("one block of the nested Span, one of the Span around it", 2, ids.size());
        assertEquals(ids, ids(embedded));
        Set<Long> spanIds = new HashSet<Long>();
        for (Span span : external.last().spans) {
            spanIds.add(span.id);
        }
        assertEquals("ids of ROOT, NESTED and BRIEF", 3, spanIds.size());
        assertEquals("the nested Span in its own block and in the one around it",
                external.blocks.get(0).span(nested).id, external.last().span(nested).id);
    }

    private void encodeOneAfterTheOther(boolean externalFirst) {
        Zico external = new Zico(), embedded = new Zico();
        LTraceOutput a = sharing(external, TraceMarker.EXTERNAL, 16, 0);
        LTraceOutput b = sharing(embedded, TraceMarker.EMBEDDED, 16, 0);
        beginRootWithNestedSpans();
        end(40);

        for (LTraceOutput output : externalFirst ? Arrays.asList(a, b) : Arrays.asList(b, a)) {
            output.start();
            output.drain(10000);
        }

        assertSameIds(external, embedded);
    }

    @Test(timeout = 30000)
    public void idsAreTheSameWhenTheExternalOutputEncodesFirst() {
        encodeOneAfterTheOther(true);
    }

    @Test(timeout = 30000)
    public void idsAreTheSameWhenTheEmbeddedOutputEncodesFirst() {
        encodeOneAfterTheOther(false);
    }

    @Test(timeout = 60000)
    public void idsAreTheSameWhenBothEncodeAtTheSameTime() {
        Zico external = new Zico(), embedded = new Zico();
        LTraceOutput a = sharing(external, TraceMarker.EXTERNAL, 16, 0);
        LTraceOutput b = sharing(embedded, TraceMarker.EMBEDDED, 16, 0);
        a.start();
        b.start();
        for (int i = 0; i < 100; i++) {
            external.blocks.clear();
            embedded.blocks.clear();
            beginRootWithNestedSpans();
            end(40);
            a.drain(10000);
            b.drain(10000);
            assertSameIds(external, embedded);
        }
    }

    @Test
    public void idsAreTheSameInASecondAttempt() {
        for (boolean externalRepeats : new boolean[] {true, false}) {
            Zico external = externalRepeats ? new Zico(REFUSED) : new Zico();
            Zico embedded = externalRepeats ? new Zico() : new Zico(REFUSED);
            LTraceOutput a = sharing(external, TraceMarker.EXTERNAL, 0, 1);
            LTraceOutput b = sharing(embedded, TraceMarker.EMBEDDED, 0, 1);

            beginRootWithNestedSpans();
            end(40);

            assertEquals(5, external.blocks.size() + embedded.blocks.size());
            assertSameIds(external, embedded);
            tracer.removeOutput(a);
            tracer.removeOutput(b);
        }
    }

    /** Runs a Span with nested ones and returns the markers of all three. */
    private List<TraceMarker> markersBesideZipkin(List<PerfTextChunk> zipkin) {
        List<TraceRecord> records = submitted();
        tracer.addOutput(new DTraceOutput(null, zipkin::add));
        beginRootWithNestedSpans();
        end(40);

        assertEquals("NESTED and ROOT", 2, records.size());
        TraceRecord around = records.get(1);
        assertEquals("NESTED and BRIEF", 2, around.numChildren());
        return Arrays.asList(around.getMarker(), around.getChild(0).getMarker(), around.getChild(1).getMarker());
    }

    @Test
    public void sharedIdsAreNoContextAndZipkinGetsNothing() {
        Zico external = new Zico(), embedded = new Zico();
        sharing(external, TraceMarker.EXTERNAL, 0, 0);
        sharing(embedded, TraceMarker.EMBEDDED, 0, 0);
        List<PerfTextChunk> zipkin = new ArrayList<PerfTextChunk>();

        for (TraceMarker marker : markersBesideZipkin(zipkin)) {
            assertNull(marker.getDstate());
        }

        assertSameIds(external, embedded);
        assertEquals(0, zipkin.size());
    }

    @Test
    public void oneOutputLeavesTheIdsOfTheMarkerUnset() {
        Zico external = new Zico();
        output(external, TraceMarker.EXTERNAL, 0, 0);
        List<PerfTextChunk> zipkin = new ArrayList<PerfTextChunk>();

        for (TraceMarker marker : markersBesideZipkin(zipkin)) {
            assertNull(marker.getDstate());
            assertEquals("drawn only now", new Random(42).nextLong(), marker.ids(new Random(42)).traceId1);
        }

        assertEquals(2, external.blocks.size());
        assertEquals(0, zipkin.size());
    }

    /** Runs one Span for each type. */
    private void spans(int... types) {
        for (int type : types) {
            begin(type, 10, 0);
            end(20);
        }
    }

    private static void awaitBlocks(Zico zico, int n) throws InterruptedException {
        while (zico.blocks.size() < n) {
            Thread.sleep(1);
        }
    }

    @Test(timeout = 30000)
    public void recordsWaitInTheQueueUntilTheTransportTakesData() throws Exception {
        SwitchedZico zico = new SwitchedZico(true);
        LTraceOutput output = output(zico, TraceMarker.EMBEDDED, 16, 0);
        output.start();

        spans(root, nested, brief);
        Thread.sleep(200);
        assertEquals(3, output.getSubmitQueue().size());
        assertEquals(0, zico.blocks.size());

        zico.turnOn();
        awaitBlocks(zico, 3);
        List<Integer> sent = new ArrayList<Integer>();
        for (Block block : zico.blocks) {
            sent.add(block.spans.get(0).type);
        }
        assertEquals(Arrays.asList(root, nested, brief), sent);
    }

    /** {@code canTake} counts only together with {@code mayWait}. */
    @Test(timeout = 30000)
    public void aTransportThatNeverWaitsIsNotAsked() throws Exception {
        SwitchedZico zico = new SwitchedZico(false);
        output(zico, TraceMarker.EXTERNAL, 16, 0).start();

        spans(root, nested, brief);

        awaitBlocks(zico, 3);
    }
}
