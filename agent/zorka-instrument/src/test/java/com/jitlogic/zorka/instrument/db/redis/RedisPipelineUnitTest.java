package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The one Span of a pipeline: of Jedis itself and of Spring Data Redis over either client. */
public class RedisPipelineUnitTest extends RedisTestBase {

    private static final String JEDIS = "com.example.redisapp.JedisScenarios";
    private static final String LETTUCE = "com.example.redisapp.LettuceScenarios";
    private static final String APP = "com.example.redisapp.PipelineScenarios";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Object jedis() {
        return app.call(JEDIS, "jedis", "cache-2", 6381);
    }

    private Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    private static java.util.Map<String, String> batch(String... more) {
        java.util.Map<String, String> m = map("db.system.name", "redis", "db.operation.name", "BATCH");
        for (int i = 0; i < more.length; i += 2) {
            m.put(more[i], more[i + 1]);
        }
        return m;
    }

    @Test
    public void aJedisPipelineSyncIsOneSpanWithItsWidth() {
        start();
        app.call(JEDIS, "pipeline", jedis(), 10, false);

        assertEquals(batch("db.operation.batch.size", "10", "server.address", "cache-2", "server.port", "6381"),
            attrs(only()));
        assertEquals("CLIENT", attr(only(), "span.kind"));
        assertEquals(calls("[redis, null, BATCH, null, cache-2]", 1), series());
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void aWidthOfOneIsNotABatchSize() {
        start();
        app.call(JEDIS, "pipeline", jedis(), 1, true);

        assertEquals(batch("server.address", "cache-2", "server.port", "6381"), attrs(only()));
    }

    @Test
    public void theSyncOfCloseAfterASyncAddsNothing() {
        start();
        app.call(JEDIS, "syncThenClose", jedis(), 3);

        assertEquals("3", String.valueOf(attr(only(), "db.operation.batch.size")));
        assertEquals(calls("[redis, null, BATCH, null, cache-2]", 1), series());
    }

    @Test
    public void thePipelineOfJedis8IsReadToo() throws IOException {
        File classes = folder.newFolder("jedis8");
        Jedis8Fakes.compileInto(classes);
        start(classes);
        app.call(JEDIS, "syncThenClose", jedis(), 4);

        assertEquals("4", String.valueOf(attr(only(), "db.operation.batch.size")));
    }

    @Test
    public void executePipelinedSuppressesTheInnerSync() {
        start();
        assertEquals(10, call("jedis", jedis(), 10, false));

        assertEquals(batch("db.operation.batch.size", "10"), attrs(only()));
        assertEquals(calls("[redis, null, BATCH, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void everyOverloadIsOneSpan() {
        start();
        call("jedis", jedis(), 2, true);
        call("jedis", jedis(), 2, false);

        assertEquals(2, spans().size());
        assertEquals("2", String.valueOf(attr(spans().get(0), "db.operation.batch.size")));
    }

    @Test
    public void lettuceCommandsOfAPipelineAreItsChildren() {
        start();
        Object connection = app.call(LETTUCE, "connect", "cache-1", 6380, 0);
        app.call(LETTUCE, "replyInsideWrite", connection);
        call("lettuce", connection, 10);

        List<TraceRecord> batches = new ArrayList<TraceRecord>();
        List<TraceRecord> sets = new ArrayList<TraceRecord>();
        for (TraceRecord r : spans()) {
            ("BATCH".equals(attr(r, "db.operation.name")) ? batches : sets).add(r);
        }
        assertEquals(1, batches.size());
        assertEquals(10, sets.size());
        assertEquals("10", String.valueOf(attr(batches.get(0), "db.operation.batch.size")));
        long parent = batches.get(0).getMarker().getDstate().getSpanId();
        for (TraceRecord set : sets) {
            assertEquals("SET", attr(set, "db.operation.name"));
            assertEquals(parent, set.getMarker().getDstate().getParentId());
        }
        assertNoSpyErrors();
    }

    @Test
    public void aCallbackThatThrowsIsAnErrorOfThePipeline() {
        start();
        RuntimeException failure = new IllegalStateException("application");
        try {
            call("failing", failure);
            fail("not thrown");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertTrue(isError(only()));
        assertEquals("java.lang.IllegalStateException", attr(only(), "error.type"));
        assertNull(attr(only(), "db.operation.batch.size"));
        assertEquals(calls("[redis, null, BATCH, null, null] java.lang.IllegalStateException", 1), series());
    }

    @Test
    public void withoutTheTracerThePipelineMetricStays() {
        start("tracer", "no");
        app.call(JEDIS, "pipeline", jedis(), 3, false);
        call("jedis", jedis(), 3, false);

        assertEquals(0, spans().size());
        assertEquals(calls("[redis, null, BATCH, null, cache-2]", 1, "[redis, null, BATCH, null, null]", 1), series());
        assertNoSpyErrors();
    }
}
