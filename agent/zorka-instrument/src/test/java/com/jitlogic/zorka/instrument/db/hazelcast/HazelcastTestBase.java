package com.jitlogic.zorka.instrument.db.hazelcast;

import com.jitlogic.zorka.instrument.db.MapTestBase;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Before;

import java.util.List;
import java.util.Map;

/** The {@code db/hazelcast} Module over the fakes of the Hazelcast client. */
public abstract class HazelcastTestBase extends MapTestBase {

    private static final String APP = "com.example.hzapp.HzScenarios";

    @Before
    public void startAgent() {
        start("db/hazelcast", fx -> new TransformingLoader(fx.agent(), "com.hazelcast.", "com.example.hzapp."));
    }

    @SuppressWarnings("unchecked")
    protected List<Object> sync(List<String> ops, Map<String, Object> opts) {
        return (List<Object>) app.call(APP, "sync", ops, opts);
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> async(String op, Map<String, Object> opts) {
        return (Map<String, Object>) app.call(APP, "async", op, opts);
    }
}
