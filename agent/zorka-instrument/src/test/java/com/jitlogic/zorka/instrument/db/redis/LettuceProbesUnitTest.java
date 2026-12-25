package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Lettuce command Spans and records, driven through the fakes. */
public class LettuceProbesUnitTest extends RedisTestBase {

    private static final String APP = "com.example.redisapp.LettuceScenarios";
    private static final String EXECUTION = "io.lettuce.core.RedisCommandExecutionException";

    private Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    private Object connect() {
        return call("connect", "cache-1", 6380, 2);
    }

    private Object send(Object connection, String keyword) {
        Object command = call("command", keyword);
        call("dispatch", connection, command);
        return command;
    }

    @Test
    public void aCommandIsOneSpanFromDispatchToComplete() {
        start();
        Object connection = connect();
        send(connection, "GET");
        assertEquals("Spans before the reply", 0, spans().size());
        call("reply", connection, 0);

        TraceRecord span = only();
        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET", "db.namespace", "2",
            "server.address", "cache-1", "server.port", "6380"), attrs(span));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertFalse(isError(span));
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1), series());
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void theFiveArgumentConnectOfLettuce7GivesTheServerToo() {
        start();
        Object connection = call("connect7", "cache-7", 6379, 0);
        send(connection, "SET");
        call("reply", connection, 0);

        assertEquals("cache-7", attr(only(), "server.address"));
        assertEquals("0", attr(only(), "db.namespace"));
    }

    @Test
    public void aTracedReactiveCommandEndsOnce() {
        start();
        Object connection = connect();
        call("tracing", connection);
        call("dispatch", connection, call("reactive", "GET"));
        call("reply", connection, 0);
        call("reply", connection, 0);
        call("cancel", connection, 0);

        assertEquals("GET", attr(only(), "db.operation.name"));
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1), series());
    }

    @Test
    public void aReplyOnAnotherThreadEndsTheSpanOnce() {
        start();
        Object connection = connect();
        call("tracing", connection);
        send(connection, "GET");
        call("replyOnOtherThread", connection, 0);
        assertEquals("ended on the completing thread", calls("[redis, 2, GET, null, cache-1]", 1), series());
        call("reply", connection, 0);

        assertFalse(isError(only()));
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aCommandHandedOnToAMasterReplicaNodeIsOneSpan() {
        start();
        Object connection = call("masterReplica");
        call("tracing", connection);
        Object node = connect();
        send(connection, "GET");
        call("handOn", connection, 0, node);
        call("reply", node, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(only()));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aCollectionHandedOnToAMasterReplicaNodeIsOneSpanPerCommand() {
        start();
        Object connection = call("masterReplica");
        call("tracing", connection);
        Object node = connect();
        call("dispatchAll", connection, Arrays.asList(call("command", "SET"), call("command", "GET")));
        call("handOnAll", connection, node);
        call("reply", node, 0);
        call("reply", node, 1);

        assertEquals(2, spans().size());
        assertEquals(calls("[redis, null, SET, null, null]", 1, "[redis, null, GET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aPlainCommandHandedOnKeepsTheAttributesOfItsFirstDispatch() {
        start();
        Object connection = call("masterReplica");
        Object node = connect();
        send(connection, "GET");
        call("handOn", connection, 0, node);
        call("reply", node, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(only()));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aCommandOfATransactionHandedOnToAMasterReplicaNodeIsOneSpan() {
        start();
        Object connection = call("masterReplica");
        call("multi", connection);
        Object node = connect();
        send(connection, "SET");
        call("handOn", connection, 0, node);
        call("reply", node, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "SET"), attrs(only()));
        assertEquals(calls("[redis, null, SET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aMasterReplicaConnectionHasNoDatabaseAlsoAfterSelect() {
        start();
        Object connection = call("masterReplicaAfterSelect", 5);
        send(connection, "GET");
        call("reply", connection, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(only()));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aCommandCancelledBeforeItsNodeConnectsIsOneSpan() {
        start();
        Object connection = call("masterReplica");
        Object node = connect();
        Object command = send(connection, "GET");
        call("cancelFuture", command);
        call("handOn", connection, 0, node);

        assertNull(attr(only(), "error.type"));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertEquals("open Spans", 0, openSpans());
        assertNoSpyErrors();
    }

    @Test
    public void aCommandTimedOutBeforeItsNodeConnectsIsOneSpan() {
        start();
        Object connection = call("masterReplica");
        Object node = connect();
        send(connection, "GET");
        String timeout = "io.lettuce.core.RedisCommandTimeoutException";
        call("fail", connection, 0, newError(timeout, "Command timed out"));
        call("handOn", connection, 0, node);

        assertEquals(timeout, attr(only(), "error.type"));
        assertEquals(calls("[redis, null, GET, null, null] " + timeout, 1), series());
        assertEquals("open Spans", 0, openSpans());
        assertNoSpyErrors();
    }

    @Test
    public void aCancelledCommandOfAHandedOnCollectionIsOneSpan() {
        start();
        Object connection = call("masterReplica");
        Object node = connect();
        Object cancelled = call("command", "SET");
        call("dispatchAll", connection, Arrays.asList(cancelled, call("command", "GET")));
        call("cancelFuture", cancelled);
        call("handOnAll", connection, node);
        call("reply", node, 1);

        assertEquals(2, spans().size());
        assertEquals(calls("[redis, null, SET, null, null]", 1, "[redis, null, GET, null, null]", 1), series());
        assertEquals("open Spans", 0, openSpans());
        assertNoSpyErrors();
    }

    @Test
    public void aReactiveCommandCancelledBeforeItsNodeConnectsIsOneSpan() {
        reactiveCancelBeforeTheHandOn(false);
    }

    @Test
    public void aTracedReactiveCommandCancelledBeforeItsNodeConnectsIsOneSpan() {
        reactiveCancelBeforeTheHandOn(true);
    }

    private void reactiveCancelBeforeTheHandOn(boolean tracing) {
        start();
        Object connection = call("masterReplica");
        if (tracing) {
            call("tracing", connection);
        }
        Object node = connect();
        Object subscription = call("subscription", "GET");
        call("subscribe", connection, subscription);
        call("cancelSubscription", subscription);
        call("handOn", connection, 0, node);

        assertNull(attr(only(), "error.type"));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertEquals("open Spans", 0, openSpans());
        assertNoSpyErrors();
    }

    @Test
    public void aReactiveCancelAfterTheReplyCountsNothing() {
        start();
        Object connection = connect();
        Object subscription = call("subscription", "GET");
        call("subscribe", connection, subscription);
        call("reply", connection, 0);
        call("cancelSubscription", subscription);

        assertFalse(isError(only()));
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1), series());
        assertEquals("open Spans", 0, openSpans());
        assertNoSpyErrors();
    }

    @Test
    public void anErrorReplyThatEndsThroughCompleteIsAnError() {
        start();
        Object connection = connect();
        call("tracing", connection);
        send(connection, "LPUSH");
        call("replyError", connection, 0, "WRONGTYPE Operation against a key holding the wrong kind of value");

        TraceRecord span = only();
        assertEquals(EXECUTION, attr(span, "error.type"));
        assertEquals("WRONGTYPE", attr(span, "db.response.status_code"));
        assertTrue(isError(span));
        assertEquals(calls("[redis, 2, LPUSH, null, cache-1] " + EXECUTION, 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void theErrorTypeOfAnErrorReplyFollowsItsPrefix() {
        start();
        Object connection = connect();
        String[][] cases = {
            {"BUSY Redis is busy running a script.", "BUSY", "io.lettuce.core.RedisBusyException"},
            {"NOSCRIPT No matching script.", "NOSCRIPT", "io.lettuce.core.RedisNoScriptException"},
            {"LOADING Redis is loading the dataset", "LOADING", "io.lettuce.core.RedisLoadingException"},
            {"READONLY You can't write", "READONLY", "io.lettuce.core.RedisReadOnlyException"},
            {"ERR", "ERR", EXECUTION},
        };
        for (int i = 0; i < cases.length; i++) {
            send(connection, "GET");
            call("replyError", connection, i, cases[i][0]);
        }
        List<TraceRecord> spans = spans();
        assertEquals(cases.length, spans.size());
        for (int i = 0; i < cases.length; i++) {
            assertEquals(cases[i][1], attr(spans.get(i), "db.response.status_code"));
            assertEquals(cases[i][2], attr(spans.get(i), "error.type"));
        }
    }

    @Test
    public void completeExceptionallyTakesTheStatusCodeOnlyFromAnErrorReply() {
        start();
        Object connection = connect();
        Object reply = newError("io.lettuce.core.RedisCommandExecutionException",
            "ERR unknown command 'x', with args beginning with: 'secret-key-1'");
        Object timeout = newError("io.lettuce.core.RedisCommandTimeoutException", "TIMEOUT Command timed out");
        send(connection, "GET");
        send(connection, "SET");
        call("fail", connection, 0, reply);
        call("fail", connection, 1, timeout);

        TraceRecord first = spans().get(0);
        TraceRecord second = spans().get(1);
        assertEquals("ERR", attr(first, "db.response.status_code"));
        assertEquals(EXECUTION, attr(first, "error.type"));
        assertNull(attr(second, "db.response.status_code"));
        assertEquals("io.lettuce.core.RedisCommandTimeoutException", attr(second, "error.type"));
        assertTrue(isError(second));
        assertNotNull(first.getException());
        assertNowhere("secret");
        assertEquals("Command timed out is no reply text",
            "TIMEOUT Command timed out", ((SymbolicException) second.getException()).getMessage());
        assertEquals(calls("[redis, 2, GET, null, cache-1] " + EXECUTION, 1,
            "[redis, 2, SET, null, cache-1] io.lettuce.core.RedisCommandTimeoutException", 1), series());
    }

    /** An exception of a fake class, made by the loader of the fakes. */
    private Object newError(String type, String message) {
        try {
            return app.loadClass(type).getConstructor(String.class).newInstance(message);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void cancelEndsWithoutAnError() {
        start();
        Object connection = connect();
        Object first = send(connection, "GET");
        send(connection, "SET");
        call("cancelFuture", first);
        call("reply", connection, 0);
        call("cancel", connection, 1);

        assertEquals(2, spans().size());
        for (TraceRecord span : spans()) {
            assertFalse(isError(span));
            assertNull(attr(span, "error.type"));
        }
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1, "[redis, 2, SET, null, cache-1]", 1), series());
    }

    @Test
    public void dispatchOfACollectionIsOneSpanPerCommand() {
        start();
        Object connection = connect();
        call("dispatchAll", connection, Arrays.asList(call("command", "SET"), call("command", "GET")));
        call("reply", connection, 1);
        call("reply", connection, 0);

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("GET", attr(spans.get(0), "db.operation.name"));
        assertEquals("SET", attr(spans.get(1), "db.operation.name"));
        assertEquals("cache-1", attr(spans.get(1), "server.address"));
    }

    @Test
    public void aReplyInsideDispatchFindsItsSpan() {
        start();
        Object connection = connect();
        call("replyInsideWrite", connection);
        send(connection, "GET");

        assertEquals("GET", attr(only(), "db.operation.name"));
        assertEquals(calls("[redis, 2, GET, null, cache-1]", 1), series());
    }

    @Test
    public void aDispatchThatThrowsEndsItsSpanWithTheError() {
        start();
        Object connection = connect();
        RuntimeException failure = new IllegalStateException("closed");
        call("failWrite", connection, failure);
        try {
            send(connection, "GET");
            fail("not thrown");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        TraceRecord span = only();
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertTrue(isError(span));
        assertEquals(calls("[redis, 2, GET, null, cache-1] java.lang.IllegalStateException", 1), series());
    }

    @Test
    public void aClusterConnectionHasNoServerAndNoDatabase() {
        start();
        try (LogCapture log = LogCapture.start()) {
            Object cluster = call("cluster");
            send(cluster, "GET");
            call("reply", cluster, 0);
            send(cluster, "GET");
            call("reply", cluster, 1);

            assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(spans().get(0)));
            assertEquals(calls("[redis, null, GET, null, null]", 2), series());
            assertEquals(new ArrayList<String>(), log.lines(ZorkaLogLevel.WARN));
        }
    }

    @Test
    public void aClusterPubSubConnectionHasNoDatabase() {
        start();
        Object connection = call("clusterPubSub");
        send(connection, "GET");
        call("reply", connection, 0);

        assertEquals(map("db.system.name", "redis", "db.operation.name", "GET"), attrs(only()));
        assertEquals(calls("[redis, null, GET, null, null]", 1), series());
        assertNoSpyErrors();
    }

    @Test
    public void aCompletionCallbackMayDispatchTheNextCommand() {
        start();
        Object connection = connect();
        Object first = call("command", "GET");
        Object next = call("command", "SET");
        call("chain", connection, first, next);
        call("dispatch", connection, first);
        call("reply", connection, 0);
        call("reply", connection, 1);

        assertEquals(2, spans().size());
        assertEquals("SET", attr(spans().get(1), "db.operation.name"));
    }

    @Test
    public void theOperationNameIsTheKeywordOrOther() {
        start();
        Object connection = connect();
        send(connection, "ft.search");
        send(connection, "not a command");
        call("reply", connection, 0);
        call("reply", connection, 1);

        assertEquals("FT.SEARCH", attr(spans().get(0), "db.operation.name"));
        assertEquals("other", attr(spans().get(1), "db.operation.name"));
    }

    @Test
    public void theGroupOffLeavesNoProbeNoSpanAndNoSeries() {
        start("redis.instrument", "no");
        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("LETTUCE_"));
        }
        Object connection = connect();
        send(connection, "GET");
        call("reply", connection, 0);
        assertEquals(0, spans().size());
        assertNull(f.agent().getMetricStore().find("db.client.operation.duration"));
    }

    @Test
    public void withoutTheTracerNoLettuceProbeIsRegistered() {
        start("tracer", "no");
        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("LETTUCE_"));
        }
        Object connection = connect();
        send(connection, "GET");
        call("reply", connection, 0);
        assertEquals(calls(), series());
    }
}
