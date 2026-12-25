package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.tuner.RankItem;
import com.jitlogic.zorka.core.spy.tuner.TraceTuningStats;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.spy.support.TestClass1;
import com.jitlogic.zorka.core.test.spy.support.TestClass2;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.jitlogic.zorka.common.util.ObjectInspector.setField;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/**
 * A method with a Probe stays traced whatever the tracer matcher says, so an exclusion by the tuner would only
 * retransform its class: the tuner neither ranks nor excludes it.
 */
public class TunerProbeMethodUnitTest extends BytecodeInstrumentationFixture {

    private static final String PROBED = "trivialMethod", PLAIN = "strMethod";

    private final FakeInstrumentation jvm = new FakeInstrumentation();

    private RealSpyRetransformer retransformer;
    private TracerTuner tuner;
    private int probed, plain;
    private long tstamp = 1000;

    public TunerProbeMethodUnitTest() {
        configProperties.setProperty("tracer.tuner.qlen", "0");
    }

    @Before
    public void setUpTuner() {
        tracer.include(spy.byMethod(TCLASS1, "~^[a-zA-Z_].*"));
        jvm.transformer = engine;
        jvm.loaded.add(TestClass1.class);
        jvm.loaded.add(TestClass2.class);
        retransformer = new RealSpyRetransformer(jvm.instrumentation, config);

        tuner = new TracerTuner(config, symbols, retransformer, agentInstance.getTracerMatcherSet());
        setField(tuner, "interval", 100L);
        setField(tuner, "minTotalCalls", 5L);
        setField(tuner, "minMethodRank", 100L);
        setField(tuner, "auto", false);
        // Starts the clock: the first stats run no cycle.
        handOver();

        probed = symbols.methodId(TCLASS1, PROBED, "()V");
        plain = symbols.methodId(TCLASS1, PLAIN, "()Ljava/lang/String;");
    }

    private SpyDefinition addProbe(SpyMatcher matcher) {
        SpyDefinition sdef = spy.instance("probe").onEnter(spy.fetchArg("E0", 0)).include(matcher);
        engine.add(sdef);
        return sdef;
    }

    private SpyDefinition addProbe() {
        return addProbe(spy.byMethod(TCLASS1, PROBED));
    }

    /** Hands the tuner the ranks (method id, rank, ...) of 1100 calls; every hand-over but the first runs a cycle. */
    private void handOver(int... ranks) {
        TraceTuningStats ts = new TraceTuningStats();
        for (int i = 0; i < ranks.length; i += 2) {
            ts.markRank(ranks[i], ranks[i + 1]);
        }
        ts.setCalls(1100);
        ts.setTstamp(tstamp += 1000);
        tuner.release(ts);
    }

    private List<Integer> rankListMids() {
        List<Integer> mids = new ArrayList<Integer>();
        for (RankItem item : tuner.getRankList()) {
            mids.add(item.getMid());
        }
        return mids;
    }

    private boolean isExcluded(int mid) {
        return agentInstance.getTracerMatcherSet().isExcluded(mid);
    }

    private String retransformed() throws InterruptedException {
        return jvm.retransformed.poll(10, TimeUnit.SECONDS);
    }

    @Test
    public void onlyAnExclusionOfAPlainMethodRetransforms() throws Exception {
        addProbe();
        instantiate(engine, TCLASS1);

        handOver(probed, 500);
        assertEquals(0, tuner.exclude(500, false));
        handOver(plain, 500);
        assertEquals(1, tuner.exclude(500, false));

        // Retransforms run one by one: the marker comes after all those of the exclusions.
        retransformer.retransform(Collections.singleton(TCLASS2));
        assertEquals(TCLASS1, retransformed());
        assertEquals(TCLASS2, retransformed());

        Object obj = instantiate(engine, TCLASS1);
        invoke(obj, PROBED);
        invoke(obj, PLAIN);
        assertEquals(Arrays.asList("traceEnter", "traceReturn"), traceBuilder.listAttr("action"));
        assertEquals(Integer.valueOf(probed), traceBuilder.get(0, "mid"));
        SymbolicMethod method = symbols.methodDef(probed);
        assertEquals(PROBED, symbols.symbolName(method.getMethodId()));
    }

    @Test
    public void aProbeMethodIsNeitherRankedNorLogged() throws Exception {
        addProbe();
        instantiate(engine, TCLASS1);

        handOver(probed, 500, plain, 250);
        assertEquals(Collections.singletonList(plain), rankListMids());
        assertEquals(1, tuner.exclude(500, true));

        assertEquals(Collections.singletonList(
                "com.jitlogic.zorka.core.test.spy.support|TestClass1|strMethod|()Ljava/lang/String;"),
                Files.readAllLines(new File(tmpDir, "tuner/_log.ztx").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void aProbeMethodTakesNoPlaceOnTheRankList() throws Exception {
        setField(tuner, "rankSize", 1);
        addProbe();
        instantiate(engine, TCLASS1);

        handOver(probed, 500, plain, 250);

        assertEquals(Collections.singletonList(plain), rankListMids());
    }

    @Test
    public void aProbeAddedAfterTheRankingKeepsItsMethodFromExclusion() throws Exception {
        instantiate(engine, TCLASS1);
        handOver(probed, 500);
        assertEquals(Collections.singletonList(probed), rankListMids());

        addProbe();
        instantiate(engine, TCLASS1);

        assertEquals(0, tuner.exclude(500, true));
        assertFalse(isExcluded(probed));
    }

    @Test
    public void aMethodWithoutTheAnnotationOfTheProbeIsExcluded() throws Exception {
        addProbe(spy.byMethodAnnotation(TCLASS1, "com.SomeTestAnnotation"));
        instantiate(engine, TCLASS1);

        assertPlainlyExcluded();
    }

    @Test
    public void aProbeMethodIsExcludedWhenProbeMethodsAreNotTracedForTheirProbe() throws Exception {
        agentInstance.getTracer().setTraceSpyMethods(false);
        addProbe();
        instantiate(engine, TCLASS1);

        assertPlainlyExcluded();
    }

    @Test
    public void aMethodIsExcludedOnceItsProbeIsGone() throws Exception {
        SpyDefinition sdef = addProbe();
        instantiate(engine, TCLASS1);
        engine.remove(sdef);
        instantiate(engine, TCLASS1);

        assertPlainlyExcluded();
    }

    private void assertPlainlyExcluded() {
        handOver(probed, 500);
        assertEquals(Collections.singletonList(probed), rankListMids());
        assertEquals(1, tuner.exclude(500, false));
        assertTrue(isExcluded(probed));
    }
}
