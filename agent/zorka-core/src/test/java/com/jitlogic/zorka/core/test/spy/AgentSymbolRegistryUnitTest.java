package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.stats.ValGetter;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.core.mbeans.AttrGetter;
import com.jitlogic.zorka.core.spy.AgentSymbolRegistry;
import com.jitlogic.zorka.core.test.support.ObjectWalk;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.*;

/**
 * The agent's compact symbol registry answers like {@link SymbolRegistry}, holds no boxed entry per method and may be
 * filled from many threads.
 */
public class AgentSymbolRegistryUnitTest extends ZorkaFixture {

    private final SymbolRegistry plain = new SymbolRegistry();
    private final AgentSymbolRegistry compact = new AgentSymbolRegistry();

    /** The same questions to both registries. */
    private void assertSameAnswers(int maxId) {
        for (int id = -1; id <= maxId; id++) {
            assertEquals("symbolName " + id, plain.symbolName(id), compact.symbolName(id));
            assertEquals("hasSymbol " + id, plain.hasSymbol(id), compact.hasSymbol(id));
            assertEquals("methodDef " + id, plain.methodDef(id), compact.methodDef(id));
            assertEquals("hasMethod " + id, plain.hasMethod(id), compact.hasMethod(id));
            assertEquals("methodDesc " + id, plain.methodDesc(id), compact.methodDesc(id));
            assertEquals("methodXDesc " + id, plain.methodXDesc(id), compact.methodXDesc(id));
        }
    }

    @Test
    public void agentUsesTheCompactRegistry() {
        assertTrue(agentInstance.getSymbolRegistry() instanceof AgentSymbolRegistry);
    }

    @Test
    public void emptyRegistryAnswersLikeSymbolRegistry() {
        assertSameAnswers(3);
        assertEquals(plain.symbolName(Integer.MAX_VALUE), compact.symbolName(Integer.MAX_VALUE));
        assertEquals(plain.methodDef(Integer.MAX_VALUE), compact.methodDef(Integer.MAX_VALUE));
    }

    @Test
    public void registeredNamesAndMethodsAnswerLikeSymbolRegistryAlsoAfterGrowth() {
        int n = 20000;
        for (int i = 0; i < n; i++) {
            String c = "some.pkg.Class" + i / 10, m = "method" + i % 100, s = i % 3 == 0 ? "()V" : "(I)V";
            assertEquals(plain.methodId(c, m, s), compact.methodId(c, m, s));
        }
        assertSameAnswers(n + 10);
        for (int i = 0; i < n; i++) {
            String c = "some.pkg.Class" + i / 10, m = "method" + i % 100, s = i % 3 == 0 ? "()V" : "(I)V";
            assertEquals("known method keeps its id", plain.methodId(c, m, s), compact.methodId(c, m, s));
            assertEquals("known symbol keeps its id", plain.symbolId(c), compact.symbolId(c));
        }
    }

    @Test
    public void nullNamesAreSymbolZero() {
        assertEquals(0, compact.symbolId(null));
        assertEquals("<null>", compact.symbolName(0));
        assertEquals(plain.methodId(null, null, null), compact.methodId(null, null, null));
        assertEquals(plain.methodId(null, "m", null), compact.methodId(null, "m", null));
        assertEquals(plain.methodId(null, null, null), compact.methodId(null, null, null));
        assertSameAnswers(5);
    }

    @Test
    public void putEntriesAnswerLikeSymbolRegistry() {
        for (SymbolRegistry r : new SymbolRegistry[] { plain, compact }) {
            r.symbolId("a");
            r.putSymbol(5000, "far");
            r.putSymbol(0, "zero");
            r.putSymbol(7, "seven");
            r.putMethod(3000, 5000, 7, 1);
            r.putMethod(0, 1, 1, 1);
            r.putMethod(9, 5000, 7, 1);
        }
        assertEquals(plain.symbolId("far"), compact.symbolId("far"));
        assertEquals(plain.symbolId("seven"), compact.symbolId("seven"));
        assertEquals("the last put id wins", 9, compact.methodId(new SymbolicMethod(5000, 7, 1)));
        assertEquals(plain.methodId(new SymbolicMethod(5000, 7, 1)), compact.methodId(new SymbolicMethod(5000, 7, 1)));
        assertEquals("ids go on after the highest one", plain.symbolId("next"), compact.symbolId("next"));
        assertEquals(plain.methodId("x", "y", "z"), compact.methodId("x", "y", "z"));
        assertSameAnswers(5010);
    }

    @Test
    public void threadsRegisteringTheSameNamesAgreeOnTheIds() throws Exception {
        final int threads = 8, methods = 20000;
        final CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<int[]>> results = new ArrayList<Future<int[]>>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(new Callable<int[]>() {
                    @Override
                    public int[] call() throws Exception {
                        int[] ids = new int[methods];
                        start.await();
                        for (int i = 0; i < methods; i++) {
                            String c = "Class" + i / 20, m = "method" + i % 20;
                            ids[i] = compact.methodId(c, m, "()V");
                            // an id seen has its definition and its names
                            SymbolicMethod def = compact.methodDef(ids[i]);
                            assertEquals(c, compact.symbolName(def.getClassId()));
                            assertEquals(m, compact.symbolName(def.getMethodId()));
                        }
                        return ids;
                    }
                }));
            }
            int[] first = results.get(0).get();
            for (Future<int[]> r : results) {
                assertArrayEquals(first, r.get());
            }
            Set<Integer> distinct = new HashSet<Integer>();
            for (int id : first) distinct.add(id);
            assertEquals(methods, distinct.size());
            assertEquals("no id is skipped", methods + 1, compact.methodId("Other", "method", "()V"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void methodsAddNoObjects() {
        for (int i = 0; i < 100; i++) compact.symbolId("name" + i);
        int before = ObjectWalk.from(compact).size();

        for (int c = 1; c <= 100; c++) {
            for (int m = 1; m <= 100; m++) compact.methodId(new SymbolicMethod(c, m, 1));
        }

        assertEquals("objects held by 10000 methods", before, ObjectWalk.from(compact).size());
    }

    @Test
    public void symbolAddsOnlyItsName() {
        for (int i = 0; i < 100; i++) compact.symbolId("name" + i);
        int before = ObjectWalk.from(compact).size();

        for (int i = 100; i < 10000; i++) compact.symbolId("name" + i);

        assertEquals("objects held by 9900 symbols", before + 9900, ObjectWalk.from(compact).size());
    }

    @Test
    public void symbolOfARedefinedIdKeepsNoId() {
        compact.putSymbol(5, "old");
        compact.putSymbol(5, "new");
        assertEquals(5, compact.symbolId("new"));
        assertEquals("new", compact.symbolName(5));
        assertEquals("a new id", 6, compact.symbolId("old"));
    }

    @Test
    public void sizeIsTheNumberOfSymbols() {
        compact.symbolId("a");
        compact.symbolId("b");
        compact.symbolId("a");

        ValGetter symbolsCreated = new AttrGetter(compact, "size()"); // as AgentInstance registers it
        assertEquals(2, symbolsCreated.get());
    }
}
