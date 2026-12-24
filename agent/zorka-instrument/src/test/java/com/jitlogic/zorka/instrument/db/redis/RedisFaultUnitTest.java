package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes: processors that throw or return null, and client objects that throw. The application's calls
 * stay as they are.
 */
public class RedisFaultUnitTest extends RedisTestBase {

    private static final String JEDIS = "com.example.redisapp.JedisScenarios";
    private static final String LETTUCE = "com.example.redisapp.LettuceScenarios";
    private static final String PIPELINE = "com.example.redisapp.PipelineScenarios";
    private static final String POOL = "com.example.redisapp.PoolScenarios";
    private static final String HOSTILE = "com.example.redisapp.HostileScenarios";

    private final AtomicInteger faults = new AtomicInteger();

    /** Registers every Probe of the Module by its own matchers, with this processor alone in each stage. */
    private void startWith(SpyProcessor fault) {
        start();
        List<SpyDefinition> own = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("LETTUCE_") || sdef.getName().startsWith("JEDIS_")
                    || sdef.getName().startsWith("DATA_REDIS_")) {
                own.add(sdef);
            }
        }
        assertEquals(12, own.size());
        stopAgent();

        start("redis.instrument", "no");
        SpyProcessor counted = rec -> {
            faults.incrementAndGet();
            return fault.process(rec);
        };
        SpyLib spy = f.agent().getSpyLib();
        for (SpyDefinition sdef : own) {
            spy.add(spy.instance(sdef.getName()).onEnter(counted).onReturn(counted).onError(counted)
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    private void assertCallsUnchanged() {
        Object connection = app.call(LETTUCE, "connect", "cache-1", 6380, 0);
        Object command = app.call(LETTUCE, "command", "GET");
        assertSame(command, app.call(LETTUCE, "dispatch", connection, command));
        app.call(LETTUCE, "reply", connection, 0);
        app.call(LETTUCE, "dispatchAll", connection, Arrays.asList(app.call(LETTUCE, "command", "SET")));
        app.call(LETTUCE, "cancel", connection, 1);
        app.call(LETTUCE, "fail", connection, 1, new IllegalStateException("closed"));

        Object jedis = app.call(JEDIS, "jedis", "cache-2", 6381);
        assertEquals("OK", app.call(JEDIS, "execute", jedis, "object", "GET"));
        assertEquals("OK", app.call(JEDIS, "direct", jedis, "ping"));
        app.call(JEDIS, "exec", jedis);
        app.call(JEDIS, "pipeline", jedis, 3, false);
        assertEquals(3, app.call(PIPELINE, "jedis", jedis, 3, false));
        Object thrown = app.call(JEDIS, "failWith", jedis, true, "ERR no");
        try {
            app.call(JEDIS, "execute", jedis, "object", "GET");
            fail("not thrown");
        } catch (RuntimeException e) {
            assertSame(thrown, e);
        }

        Object pool = app.call(POOL, "pool", 1, "pool0");
        app.call(POOL, "borrow", pool);
        try {
            app.call(POOL, "borrow", pool);
            fail("not thrown");
        } catch (RuntimeException e) {
            assertEquals("Could not get a resource from the pool", e.getMessage());
        }
        assertTrue("faults " + faults, faults.get() >= 12);
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWith(rec -> {
            throw new IllegalStateException("injected fault");
        });
        assertCallsUnchanged();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWith(rec -> null);
        assertCallsUnchanged();
    }

    @Test
    public void aLettuceCommandWhoseMembersThrowStillGivesOneSpan() {
        start();
        Object connection = app.call(LETTUCE, "cluster");
        app.call(LETTUCE, "dispatch", connection, app.call(HOSTILE, "command"));
        app.call(LETTUCE, "reply", connection, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "other"), attrs(only()));
        assertNoSpyErrors();
    }

    @Test
    public void aJedisCommandWhoseMembersThrowStillGivesOneSpan() {
        start();
        assertEquals("OK", app.call(HOSTILE, "execute"));

        assertEquals(map("db.system.name", "redis", "db.operation.name", "other"), attrs(only()));
        assertNoSpyErrors();
    }
}
