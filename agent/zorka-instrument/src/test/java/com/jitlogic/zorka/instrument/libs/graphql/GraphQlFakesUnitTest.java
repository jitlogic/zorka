package com.jitlogic.zorka.instrument.libs.graphql;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

/** The GraphQL fakes load child first through the agent's transformer and an execution runs through them. */
public class GraphQlFakesUnitTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> run(TransformingLoader loader, Object... args) {
        return (Map<String, Object>) loader.call(GraphQlFixture.APP, "execute", args);
    }

    @Test
    public void transformedFakesLoadChildFirstAndExecutionsRun() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            TransformingLoader loader = new TransformingLoader(f.agent(), GraphQlFixture.PREFIXES);
            assertNotSame(graphql.GraphQL.class, loader.loadClass("graphql.GraphQL"));

            Map<String, Object> r = run(loader, "query", "GetBook", Collections.emptyList(), "nested");
            assertEquals(Boolean.TRUE, r.get("response"));
            assertEquals(Boolean.TRUE, r.get("sameInput"));
            assertEquals(0, r.get("errors"));

            assertEquals(1, run(loader, null, null, Collections.emptyList(), "").get("errors"));
            assertEquals(2, run(loader, "query", "Failing", Arrays.asList("INTERNAL_ERROR", "DataFetchingException"),
                "").get("errors"));
            assertEquals(1, run(loader, "query", null, Collections.emptyList(), "abort").get("errors"));
            assertEquals(Boolean.FALSE, run(loader, "query", null, Collections.emptyList(), "fail").get("response"));
            assertEquals(0, run(loader, "query", null, Collections.emptyList(), "").get("privateReads"));
        }
    }
}
