package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

/** The gRPC fakes load child first through the agent's transformer and a call runs through them. */
public class GrpcFakesUnitTest {

    @Test
    public void transformedFakesLoadChildFirstAndAServerCallRuns() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            TransformingLoader loader = new TransformingLoader(f.agent(), GrpcFixture.PREFIXES);
            assertNotSame(io.grpc.Metadata.class, loader.loadClass("io.grpc.Metadata"));

            @SuppressWarnings("unchecked")
            Map<String, Object> r = (Map<String, Object>) loader.call(GrpcFixture.APP, "serverUnary", "OK",
                Collections.emptyMap());

            assertEquals("OK", r.get("code"));
            assertEquals(Collections.singletonList("echo hello"), r.get("sent"));
        }
    }
}
