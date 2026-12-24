package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.db.infinispan.Hotrod15Fakes;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Every processor of the {@code hazelcast} and {@code infinispan} Probes throws, or returns null: every faked call
 * keeps its result or its exception. Unexpected values are the fault injection kit's
 * ({@code FaultInjectionUnitTest}).
 */
public class MapCallsFaultUnitTest extends MapTestBase {

    @ClassRule
    public static final TemporaryFolder CLASSES = new TemporaryFolder();

    @BeforeClass
    public static void compileFakes() {
        Hotrod15Fakes.compileInto(CLASSES.getRoot());
    }

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };

    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** The outcomes of every kind of faked call. */
    private interface Scenarios {
        String run();
    }

    /** The request count of the Hot Rod fake's server grows from run to run. */
    private static String outcomes(Scenarios scenarios) {
        return scenarios.run().replaceAll("requests=\\d+", "requests=");
    }

    private void unchangedWith(SpyProcessor fault, int definitions, Scenarios scenarios) {
        String expected = outcomes(scenarios);
        List<SpyDefinition> faulty = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("HZ_") || sdef.getName().startsWith("ISPN_")) {
                faulty.add(sdef.mapProcessors(p -> fault));
            }
        }
        assertEquals(definitions, faulty.size());
        f.agent().getSpyLib().add(faulty.toArray(new SpyDefinition[0]));
        faults.set(0);

        assertEquals(expected, outcomes(scenarios));
        assertTrue("the faulty processors ran", faults.get() > 0);
    }

    private static final List<String> HZ_SYNC = Arrays.asList("get", "put", "size", "getAll");
    private static final String[] HZ_ASYNC = {"getAsync", "putAsync", "submitToKey", "putAllAsync"};

    private String hazelcast() {
        String app = "com.example.hzapp.HzScenarios";
        IllegalStateException error = new IllegalStateException("boom");
        StringBuilder sb = new StringBuilder();
        sb.append(this.app.call(app, "sync", HZ_SYNC, opts()));
        sb.append(this.app.call(app, "sync", HZ_SYNC, opts("near", true)));
        sb.append(this.app.call(app, "sync", HZ_SYNC, opts("error", error)));
        for (String op : HZ_ASYNC) {
            sb.append(this.app.call(app, "async", op, opts("partitionLookup", true)));
            sb.append(this.app.call(app, "async", op, opts("failure", error)));
            sb.append(this.app.call(app, "async", op, opts("unreachable", error)));
            sb.append(this.app.call(app, "async", op, opts("refuse", error)));
        }
        return sb.toString();
    }

    private static final List<String> ISPN_SYNC = Arrays.asList("get", "put", "replaceIfSame", "compute", "size");
    private static final String[] ISPN_ASYNC = {"getAsync", "putAsync", "replaceAsyncIfSame", "putAllAsync"};

    private String infinispan(String transport) {
        String app = "com.example.ispnapp.IspnScenarios";
        IllegalStateException error = new IllegalStateException("boom");
        StringBuilder sb = new StringBuilder();
        sb.append(this.app.call(app, "sync", ISPN_SYNC, opts("transport", transport)));
        sb.append(this.app.call(app, "sync", ISPN_SYNC, opts("transport", transport, "wrap", "delegating")));
        sb.append(this.app.call(app, "sync", ISPN_SYNC, opts("transport", transport, "failure", error)));
        for (String op : ISPN_ASYNC) {
            sb.append(this.app.call(app, "async", op, opts("transport", transport)));
            sb.append(this.app.call(app, "async", op, opts("transport", transport, "failure", error)));
        }
        return sb.toString();
    }

    private void hazelcastUnchangedWith(SpyProcessor fault) {
        start("db/hazelcast", fx -> new TransformingLoader(fx.agent(), "com.hazelcast.", "com.example.hzapp."));
        unchangedWith(fault, 4, this::hazelcast);
    }

    private void infinispanUnchangedWith(SpyProcessor fault, String transport) {
        start("db/infinispan", fx -> new TransformingLoader(fx.agent(),
            transport != null ? CLASSES.getRoot() : null, "org.infinispan.", "com.example.ispnapp."));
        unchangedWith(fault, 6, () -> infinispan(transport));
    }

    @Test
    public void hazelcastCallsAreUnchangedWhenProcessorsThrow() {
        hazelcastUnchangedWith(throwing);
    }

    @Test
    public void hazelcastCallsAreUnchangedWhenProcessorsReturnNull() {
        hazelcastUnchangedWith(returningNull);
    }

    @Test
    public void hotRod14CallsAreUnchangedWhenProcessorsThrow() {
        infinispanUnchangedWith(throwing, null);
    }

    @Test
    public void hotRod14CallsAreUnchangedWhenProcessorsReturnNull() {
        infinispanUnchangedWith(returningNull, null);
    }

    @Test
    public void hotRod15CallsAreUnchangedWhenProcessorsThrow() {
        infinispanUnchangedWith(throwing, Hotrod15Fakes.TRANSPORT);
    }

    @Test
    public void hotRod15CallsAreUnchangedWhenProcessorsReturnNull() {
        infinispanUnchangedWith(returningNull, Hotrod15Fakes.TRANSPORT);
    }
}
