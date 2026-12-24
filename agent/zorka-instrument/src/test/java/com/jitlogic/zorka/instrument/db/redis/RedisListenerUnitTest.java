package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The Spans of the pub/sub and stream listeners of Spring Data Redis, and that the Probes only observe. */
public class RedisListenerUnitTest extends RedisTestBase {

    private static final String APP = "com.example.redisapp.ListenerScenarios";
    private static final byte[] PATTERN = "secret-pattern.*".getBytes();

    /** What the error handler of the container got. */
    private final List<Throwable> handled = Collections.synchronizedList(new ArrayList<Throwable>());
    private final Consumer<Throwable> handler = handled::add;

    private Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    private void deliver(Object listener, Object message, byte[] pattern) {
        call("deliver", listener, message, pattern, handler);
    }

    /** One channel message to a new listener of the kind. */
    private Object deliver(String kind) {
        Object listener = call("listener", kind);
        deliver(listener, call("message"), null);
        return listener;
    }

    private void failWith(RuntimeException e) {
        call("failWith", e);
    }

    private String function() {
        return (String) attr(only(), "code.function.name");
    }

    /** What the application sees of a listener call on this thread afterwards: its own Span is not marked. */
    private void assertNoListenerSpanOpen() {
        out.clear();
        failWith(new IllegalStateException("outside a container"));
        call("callInSpan", call("listener", "adapter"), call("message"));
        assertEquals("BATCH", attr(only(), "db.operation.name"));
        assertFalse("the Span around an adapter the application calls is marked", isError(only()));
        assertNull(attr(only(), "error.type"));
    }

    private static Map<String, String> listenerSpan(String operation, String... more) {
        Map<String, String> m = map("db.system.name", "redis", "db.operation.name", operation);
        m.putAll(map(more));
        return m;
    }

    // Spans

    @Test
    public void aMessageOnAThreadWithoutATraceIsOneRootSpan() throws Exception {
        start();
        Object listener = call("listener", "plain");
        Thread t = new Thread(() -> {
            deliver(listener, call("message"), null);
            deliver(listener, call("message"), null);
        });
        t.start();
        t.join();

        assertEquals(2, spans().size());
        for (TraceRecord span : spans()) {
            assertEquals(listenerSpan("pubsub.message"), attrs(span));
            assertEquals("CONSUMER", attr(span, "span.kind"));
            assertEquals(0L, span.getMarker().getDstate().getParentId());
            assertFalse(isError(span));
        }
        assertNoSpyErrors();
    }

    @Test
    public void aMessageInsideATraceIsAChildSpan() {
        start();
        call("deliverInSpan", call("listener", "plain"), call("message"), handler);

        // a nested Span is submitted on its own and is part of its parent's Call Tree too
        Set<TraceRecord> distinct = Collections.newSetFromMap(new IdentityHashMap<TraceRecord, Boolean>());
        distinct.addAll(spans());
        assertEquals(2, distinct.size());
        Map<Object, TraceRecord> byOperation = new HashMap<Object, TraceRecord>();
        for (TraceRecord span : distinct) {
            byOperation.put(attr(span, "db.operation.name"), span);
        }
        TraceRecord outer = byOperation.get("BATCH");
        TraceRecord span = byOperation.get("pubsub.message");
        assertEquals(outer.getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
    }

    @Test
    public void aMessageOfAPatternSubscriptionHasTheSameOperation() {
        start();
        deliver(call("listener", "plain"), call("message"), PATTERN.clone());

        assertEquals(listenerSpan("pubsub.message"), attrs(only()));
    }

    @Test
    public void listenersMakeNoMetric() {
        start();
        deliver("plain");
        call("emit", "map", call("record"));

        assertEquals(calls(), series());
    }

    // Names

    @Test
    public void aPlainListenerIsNamedByItsClass() {
        start();
        deliver("plain");
        assertEquals(APP + "$PlainListener.onMessage", function());
    }

    @Test
    public void aLambdaIsNamedByTheClassThatHoldsIt() {
        start();
        deliver("lambda");
        assertEquals(APP + ".onMessage", function());
    }

    @Test
    public void anAdapterIsNamedByItsDelegateAndMethod() {
        start();
        deliver("adapter");
        assertEquals(APP + "$Pojo.handleMessage", function());
    }

    @Test
    public void anAdapterIsNamedByItsConfiguredMethod() {
        start();
        deliver("adapter-method");
        assertEquals(APP + "$Pojo.take", function());
    }

    @Test
    public void anAdapterOfAMessageListenerIsNamedByTheListener() {
        start();
        deliver("adapter-listener");
        assertEquals(APP + "$PlainListener.onMessage", function());
    }

    @Test
    public void anAdapterThatIsItsOwnDelegateIsNamedByItself() {
        start();
        deliver("adapter-own");
        assertEquals(APP + "$OwnAdapter.handleMessage", function());
    }

    @Test
    public void anAnnotatedMethodIsNamedByBeanAndMethod() {
        start();
        deliver("annotated");
        assertEquals(APP + "$Pojo.annotated", function());
    }

    // Errors

    @Test
    public void anErrorOfAPlainListenerMarksTheSpan() {
        start();
        RuntimeException failure = new IllegalArgumentException("application");
        failWith(failure);
        deliver("plain");

        assertTrue(isError(only()));
        assertEquals(listenerSpan("pubsub.message", "error.type", "java.lang.IllegalArgumentException"),
            attrs(only()));
        assertEquals(1, handled.size());
        assertSame(failure, handled.get(0));

        out.clear();
        failWith(null);
        deliver("plain");
        assertFalse("the next message is clean", isError(only()));
        assertEquals(listenerSpan("pubsub.message"), attrs(only()));
    }

    @Test
    public void anErrorInAnAdapterIsNamedByItsCause() {
        start();
        RuntimeException failure = new IllegalArgumentException("application");
        failWith(failure);
        Object adapter = deliver("adapter");

        assertTrue(isError(only()));
        assertEquals("java.lang.IllegalArgumentException", attr(only(), "error.type"));
        assertSame(failure, ((Throwable) call("logged", adapter)).getCause());
        assertEquals("the container never learns of it", 0, handled.size());
    }

    @Test
    public void aMethodThatCannotBeInvokedLeavesNoPayloadInTheTrace() {
        start();
        Object adapter = deliver("adapter-missing-method");

        assertTrue(((Throwable) call("logged", adapter)).getMessage().contains("secret-body"));
        assertTrue(isError(only()));
        assertEquals("java.lang.NoSuchMethodException", attr(only(), "error.type"));
        assertNowhere("secret");
    }

    @Test
    public void thePayloadInThatMessageIsHiddenWithTheGroupOff() {
        start("redis.instrument", "no");
        Throwable wrapper = (Throwable) call("logged", deliver("adapter-missing-method"));
        assertTrue(TraceHandler.getExceptionMessageRule().hides(wrapper));
    }

    @Test
    public void anErrorOfAnAnnotatedMethodDoesNotMarkTheSpan() {
        start();
        failWith(new IllegalStateException("application"));
        deliver("annotated");

        assertFalse(isError(only()));
        assertNull(attr(only(), "error.type"));
    }

    @Test
    public void anAdapterCalledOutsideAContainerMarksNothing() {
        start();
        assertNoListenerSpanOpen();
    }

    // Streams

    @Test
    public void aRecordIsOneSpanNamedByTheListener() {
        start();
        call("emit", "map", call("record"));

        assertEquals(listenerSpan("stream.message"), attrs(only()));
        assertEquals(APP + "$MapListener.onMessage", function());
        assertEquals("CONSUMER", attr(only(), "span.kind"));
        assertNoSpyErrors();
    }

    @Test
    public void aListenerOfAnyRecordIsOneSpan() {
        start();
        call("emit", "record", call("record"));
        assertEquals(APP + "$RecordListener.onMessage", function());
    }

    @Test
    public void anInheritedOnMessageIsOneSpanNamedByTheObjectsClass() {
        start();
        call("emit", "inheriting", call("record"));
        assertEquals(APP + "$InheritingListener.onMessage", function());
    }

    @Test
    public void aListenerThatDelegatesToAnotherIsOneSpan() {
        start();
        call("emit", "delegating", call("record"));
        assertEquals(APP + "$DelegatingListener.onMessage", function());
    }

    @Test
    public void anErrorOfAStreamListenerReachesItsCaller() {
        start();
        RuntimeException failure = new IllegalArgumentException("application");
        failWith(failure);
        try {
            call("emit", "map", call("record"));
            fail("not thrown");
        } catch (IllegalArgumentException e) {
            assertSame(failure, e);
        }
        assertTrue(isError(only()));
        assertEquals(listenerSpan("stream.message", "error.type", "java.lang.IllegalArgumentException"),
            attrs(only()));
    }

    // The Probes only observe

    @Test
    public void aPubSubListenerGetsTheSameObjectsAndNoOtherCallIsMadeOnThem() {
        start();
        Object message = call("message");
        byte[] pattern = PATTERN.clone();
        deliver(call("listener", "plain"), message, pattern);

        List<?> received = (List<?>) call("received");
        assertSame(message, received.get(0));
        assertSame(pattern, received.get(1));
        assertArrayEquals(PATTERN, pattern);
        assertEquals("calls on the message", 1, call("calls", message));
        assertEquals(1, spans().size());
        assertNowhere("secret");
    }

    @Test
    public void aStreamListenerGetsTheSameRecordAndNoOtherCallIsMadeOnIt() {
        start();
        for (String kind : new String[] {"map", "record", "inheriting", "delegating", "hostile"}) {
            Object record = call("record");
            call("emit", kind, record);
            List<?> received = (List<?>) call("received");
            assertSame(kind, record, received.get(received.size() - 1));
            assertEquals(kind, 1, call("calls", record));
        }
        assertEquals(5, spans().size());
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void overridableMethodsOfListenersAreNotCalled() {
        start();
        deliver("hostile");
        deliver("adapter-hostile");
        deliver("annotated-hostile");
        call("emit", "hostile", call("record"));

        List<String> names = new ArrayList<String>();
        for (TraceRecord span : spans()) {
            names.add((String) attr(span, "code.function.name"));
        }
        assertEquals(Arrays.asList(APP + "$HostileListener.onMessage", APP + "$HostilePojo.take",
            APP + "$Pojo.annotated", APP + "$HostileStreamListener.onMessage"), names);
        assertEquals(0, handled.size());
        assertEquals("deliveries", 2 + 2 + 1 + 1, ((List<?>) call("received")).size());
        assertNowhere("secret");
        assertNoSpyErrors();
    }

    @Test
    public void nothingIsLeftOnTheThreadAfterAReturn() {
        start();
        deliver("plain");
        assertNoListenerSpanOpen();
    }

    @Test
    public void nothingIsLeftOnTheThreadAfterAListenerError() {
        start();
        failWith(new IllegalStateException("application"));
        deliver("plain");
        assertNoListenerSpanOpen();
    }

    @Test
    public void nothingIsLeftOnTheThreadAfterAnErrorHandlerThatThrows() {
        start();
        RuntimeException failure = new IllegalStateException("application");
        RuntimeException second = new IllegalArgumentException("handler");
        failWith(failure);
        Consumer<Throwable> throwing = e -> {
            throw second;
        };
        try {
            call("deliver", call("listener", "plain"), call("message"), null, throwing);
            fail("not thrown");
        } catch (IllegalArgumentException e) {
            assertSame(second, e);
        }
        assertTrue(isError(only()));
        assertEquals("java.lang.IllegalStateException", attr(only(), "error.type"));
        assertNoListenerSpanOpen();
    }

    // Registration

    private void assertNotRegistered() {
        for (String name : new String[] {"REDIS_PUBSUB_LISTENER", "REDIS_STREAM_LISTENER", "REDIS_PUBSUB_ERROR"}) {
            assertFalse(name, f.sdefs().containsKey(name));
        }
        deliver("plain");
        call("emit", "map", call("record"));
        assertEquals(0, spans().size());
    }

    @Test
    public void withoutTheTracerNoneIsRegistered() {
        start("tracer", "no");
        assertNotRegistered();
    }

    @Test
    public void withTheGroupOffNoneIsRegistered() {
        start("redis.instrument", "no");
        assertNotRegistered();
    }
}
