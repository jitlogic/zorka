package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.ZorkaLogLevel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Jedis command and transaction Spans and records, driven through the fakes. */
public class JedisCommandUnitTest extends RedisTestBase {

    private static final String APP = "com.example.redisapp.JedisScenarios";
    private static final String DATA_EXCEPTION = "redis.clients.jedis.exceptions.JedisDataException";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    private Object connect() {
        return call("jedis", "cache-2", 6381);
    }

    private List<String> operations() {
        List<String> ret = new ArrayList<String>();
        for (TraceRecord r : spans()) {
            ret.add((String) attr(r, "db.operation.name"));
        }
        return ret;
    }

    @Test
    public void eachExecuteCommandOverloadIsOneSpan() {
        start();
        Object jedis = connect();
        call("execute", jedis, "object", "GET");

        TraceRecord span = only();
        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET", "server.address", "cache-2",
            "server.port", "6381"), attrs(span));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertFalse(isError(span));

        call("execute", jedis, "arguments", "SET");
        call("execute", jedis, "protocol", "ft.search");
        assertEquals(java.util.Arrays.asList("GET", "SET", "FT.SEARCH"), operations());
        assertEquals(calls("[redis, null, GET, null, cache-2]", 1, "[redis, null, SET, null, cache-2]", 1,
            "[redis, null, FT.SEARCH, null, cache-2]", 1), series());
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void aDirectMethodIsOneSpanNamedAfterItsCommand() {
        start();
        Object jedis = connect();
        String[] methods = {"ping", "ping(message)", "select", "publish", "watch", "unwatch", "flushDB", "flushAll",
            "dbSize", "info", "echo", "get"};
        for (String method : methods) {
            call("direct", jedis, method);
        }
        assertEquals(java.util.Arrays.asList("PING", "PING", "SELECT", "PUBLISH", "WATCH", "UNWATCH", "FLUSHDB",
            "FLUSHALL", "DBSIZE", "INFO", "ECHO", "GET"), operations());
        assertEquals("cache-2", attr(spans().get(0), "server.address"));
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void execAndDiscardAreOneSpanEach() {
        start();
        Object jedis = connect();
        call("exec", jedis);
        call("discard", jedis);

        assertEquals(java.util.Arrays.asList("EXEC", "DISCARD"), operations());
        assertEquals("cache-2", attr(spans().get(0), "server.address"));
        assertNoSpyErrors();
    }

    @Test
    public void theTransactionOfJedis8IsOneSpanToo() throws IOException {
        java.io.File classes = folder.newFolder("jedis8");
        Jedis8Fakes.compileInto(classes);
        start(classes);
        Object jedis = connect();
        call("exec", jedis);
        call("discard", jedis);

        assertEquals(java.util.Arrays.asList("EXEC", "DISCARD"), operations());
        assertEquals("cache-2", attr(spans().get(0), "server.address"));
        assertNoSpyErrors();
    }

    @Test
    public void anErrorReplyIsAnErrorWithItsStatusCode() {
        start();
        Object jedis = connect();
        Object thrown = call("failWith", jedis, true,
            "WRONGTYPE Operation against a key holding the wrong kind of value secret-key-1");
        try {
            call("execute", jedis, "object", "LPUSH");
            fail("not thrown");
        } catch (RuntimeException e) {
            assertSame(thrown, e);
        }

        TraceRecord span = only();
        assertEquals("WRONGTYPE", attr(span, "db.response.status_code"));
        assertEquals(DATA_EXCEPTION, attr(span, "error.type"));
        assertTrue(isError(span));
        assertEquals(calls("[redis, null, LPUSH, null, cache-2] " + DATA_EXCEPTION, 1), series());
        assertNowhere("secret");
    }

    @Test
    public void anotherExceptionGivesNoStatusCode() {
        start();
        Object jedis = connect();
        call("failWith", jedis, false, "ERR not a reply");
        try {
            call("direct", jedis, "ping");
            fail("not thrown");
        } catch (RuntimeException e) {
            assertEquals("ERR not a reply", e.getMessage());
        }
        assertNull(attr(only(), "db.response.status_code"));
        assertEquals("redis.clients.jedis.exceptions.JedisException", attr(only(), "error.type"));
    }

    @Test
    public void aCustomSocketFactoryGivesNoServer() {
        start();
        try (LogCapture log = LogCapture.start()) {
            call("execute", call("custom"), "object", "GET");

            assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(only()));
            assertEquals(new ArrayList<String>(), log.lines(ZorkaLogLevel.WARN));
        }
    }

    @Test
    public void withoutTheTracerTheMetricStays() {
        start("tracer", "no");
        call("execute", connect(), "object", "GET");

        assertEquals(0, spans().size());
        assertEquals(calls("[redis, null, GET, null, cache-2]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void theGroupOffLeavesNoProbe() {
        start("redis.instrument", "no");
        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("JEDIS_"));
        }
        call("execute", connect(), "object", "GET");
        assertEquals(0, spans().size());
        assertNull(f.agent().getMetricStore().find("db.client.operation.duration"));
    }
}
