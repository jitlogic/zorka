package com.jitlogic.zorka.instrument.db.infinispan;

import com.jitlogic.zorka.instrument.db.MapTestBase;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Before;

import java.util.List;
import java.util.Map;

/** The {@code db/infinispan} Module over the fakes of the Hot Rod client. */
public abstract class InfinispanTestBase extends MapTestBase {

    static final String APP = "com.example.ispnapp.IspnScenarios";
    static final String[] PREFIXES = {"org.infinispan.", "com.example.ispnapp."};

    @Before
    public void startAgent() {
        start("db/infinispan", fx -> new TransformingLoader(fx.agent(), PREFIXES));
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
