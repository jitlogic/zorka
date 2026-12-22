package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.Handler;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * MVC streams ({@code SPRING_MVC_STREAM_*}) on the instrumented stub
 * {@code ResponseBodyEmitter}: the stream state is attached at {@code initialize} on the request thread, each
 * {@code sendInternal} is one event with the sizes of its {@code CharSequence} and {@code byte[]} parts, early sends
 * are counted once (not again in the replay of {@code initialize}), and an {@code IOException} of a send makes the
 * close reason {@code disconnect}.
 */
public class SpringMvcStreamUnitTest extends SpringMvcTestBase {

    /** Handler writing nothing; fails with an {@code IOException} from send number {@code failFrom} on (0: never). */
    static final class TestHandler implements Handler {
        final List<Set<DataWithMediaType>> sent = new ArrayList<Set<DataWithMediaType>>();
        final int failFrom;

        TestHandler(int failFrom) {
            this.failFrom = failFrom;
        }

        @Override
        public void send(Set<DataWithMediaType> items) throws IOException {
            sent.add(items);
            if (failFrom > 0 && sent.size() >= failFrom) {
                throw new IOException("Broken pipe");
            }
        }

        @Override
        public void send(Object data, org.springframework.http.MediaType mediaType) throws IOException {
            send(parts(data));
        }
    }

    private Object emitter() {
        return f.instantiate("org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter");
    }

    /** Calls a method of the instrumented stub by name and arity; @return what it threw (null: it returned) */
    static Throwable invoke(Object target, String name, Object... args) {
        Method found = null;
        for (Method m : target.getClass().getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == args.length
                && (args.length == 0 || m.getParameterTypes()[0].isInstance(args[0]))
                && (found == null || found.getParameterTypes()[0] == Object.class)) {
                found = m;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("no method " + name);
        }
        found.setAccessible(true);
        try {
            found.invoke(target, args);
            return null;
        } catch (InvocationTargetException e) {
            return e.getCause();
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static Set<DataWithMediaType> parts(Object... data) {
        Set<DataWithMediaType> ret = new LinkedHashSet<DataWithMediaType>();
        for (Object d : data) {
            ret.add(new DataWithMediaType(d, null));
        }
        return ret;
    }

    /** Runs {@code body} inside one servlet request to {@code /stream}; @return the attributes of its server Span */
    private Map<String, Object> request(Runnable body) {
        Object servlet = f.instantiate("com.example.http.TestServlet", body);
        f.clear();
        ((javax.servlet.Servlet) servlet).service(new MvcRequest("GET", "/stream"), new MvcResponse());
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return f.attrs(spans.get(0));
    }

    private HttpModule http() {
        return f.fixture().module(HttpModule.class);
    }

    @Test
    public void streamStateIsAttachedAtInitialize() {
        final Object emitter = emitter();
        final boolean[] seen = new boolean[2];
        Map<String, Object> a = request(() -> {
            seen[0] = http().stream(emitter) != null;
            assertNull(invoke(emitter, "initialize", new TestHandler(0)));
            seen[1] = http().stream(emitter) != null;
        });

        assertFalse("nothing before initialize", seen[0]);
        assertTrue(seen[1]);
        assertEquals(Boolean.TRUE, a.get("http.response.streaming"));
        assertEquals(0L, a.get("http.response.stream.events"));
        assertEquals("complete", a.get("http.response.stream.close"));
        assertEquals(1L, f.zabbix("http.server.stream.calls[GET,(unmatched),complete]"));
        assertEquals(0L, f.zabbix("http.server.calls[]"));
    }

    @Test
    public void eachSendIsOneEventCountingTextAndBytePartsOnly() {
        final Object emitter = emitter();
        final TestHandler h = new TestHandler(0);
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "initialize", h));
            assertNull(invoke(emitter, "send", (Object) "h\u00e9llo"));
            assertNull(invoke(emitter, "send", (Object) new byte[10]));
            assertNull(invoke(emitter, "send", Arrays.asList(1, 2, 3)));
            assertNull(invoke(emitter, "send", parts("data:", new StringBuilder("x"), "\n\n")));
            assertNull(invoke(emitter, "send", parts()));
        });

        assertEquals(4, h.sent.size());
        assertEquals(4L, a.get("http.response.stream.events"));
        assertEquals(6L + 10L + 0L + 8L, a.get("http.response.stream.size"));
    }

    @Test
    public void earlySendsAreCountedOnceWhenMadeNotInTheReplay() {
        final Object emitter = emitter();
        final TestHandler h = new TestHandler(0);
        Map<String, Object> a = request(() -> {
            for (int i = 0; i < 3; i++) {
                assertNull(invoke(emitter, "send", (Object) ("early" + i)));
            }
            assertNull(invoke(emitter, "initialize", h));
            assertNull(invoke(emitter, "send", (Object) "late1"));
            assertNull(invoke(emitter, "send", (Object) "late2"));
        });

        assertEquals("replay in one call, then two sends", 3, h.sent.size());
        assertEquals(5L, a.get("http.response.stream.events"));
        assertEquals(3L * 6L + 2L * 5L, a.get("http.response.stream.size"));
    }

    /** 6.2+: a feeder's send between {@code initialize} ENTER and its lock is counted; the replay still is not. */
    @Test
    public void sendOfAnotherThreadDuringInitializeIsCounted() throws Exception {
        final Object emitter = emitter();
        final TestHandler h = new TestHandler(0);
        java.lang.reflect.Field hook = emitter.getClass().getDeclaredField("beforeLock");
        hook.setAccessible(true);
        hook.set(emitter, (Runnable) () -> {
            Thread feeder = new Thread(() -> invoke(emitter, "send", parts("feeder")));
            feeder.start();
            try {
                feeder.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "send", parts("early")));
            assertNull(invoke(emitter, "initialize", h));
            assertNull(invoke(emitter, "send", parts("late")));
        });

        assertEquals("replay in one call, then one send", 2, h.sent.size());
        assertEquals(3L, a.get("http.response.stream.events"));
        assertEquals(5L + 6L + 4L, a.get("http.response.stream.size"));
    }

    /** {@code send(Object)} lines (NDJSON): each one event, early ones too, without {@code sendInternal}. */
    @Test
    public void sendOfObjectsIsOneEventEachEarlyOnesIncluded() {
        final Object emitter = emitter();
        final TestHandler h = new TestHandler(0);
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "send", (Object) "\"line-0\"\n"));
            assertNull(invoke(emitter, "send", (Object) "\"line-1\"\n"));
            assertNull(invoke(emitter, "initialize", h));
            for (int i = 2; i < 5; i++) {
                assertNull(invoke(emitter, "send", (Object) ("\"line-" + i + "\"\n")));
            }
        });

        assertEquals("replay in one call, then three writes", 4, h.sent.size());
        assertEquals(5L, a.get("http.response.stream.events"));
        assertEquals(5L * 9L, a.get("http.response.stream.size"));
    }

    /** JSON lines of a reactive value: the element and its newline ({@code JsonEmitterSubscriber}) are one event. */
    @Test
    public void jsonElementAndItsNewlineAreOneEvent() {
        for (boolean legacy : new boolean[]{false, true}) {
            f.clear();
            Map<String, Object> a = scenario("reactive", legacy, true, new Object[]{"{}", "[1]", "\n"});
            assertEquals("legacy=" + legacy, 3L, a.get("http.response.stream.events"));
            assertEquals("legacy=" + legacy, 2L + 3L + 1L + 3L, a.get("http.response.stream.size"));
        }
    }

    /** A {@code "\n"} that is no JSON-lines separator is an event: an element of a text stream, early or late. */
    @Test
    public void newlineElementOfATextStreamIsAnEvent() {
        for (boolean legacy : new boolean[]{false, true}) {
            f.clear();
            Map<String, Object> a = scenario("reactive", legacy, false, new Object[]{"\n", "ab", "\n"});
            assertEquals("legacy=" + legacy, 3L, a.get("http.response.stream.events"));
            assertEquals("legacy=" + legacy, 4L, a.get("http.response.stream.size"));
        }
    }

    @Test
    public void newlineSentByTheApplicationIsAnEvent() {
        final Object emitter = emitter();
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "initialize", new TestHandler(0)));
            assertNull(invoke(emitter, "send", (Object) "\n"));
        });

        assertEquals(1L, a.get("http.response.stream.events"));
        assertEquals(1L, a.get("http.response.stream.size"));
    }

    /** The failed SSE event is counted before its failure ends the async request, on either call graph. */
    @Test
    public void failedSseEventIsCounted() {
        for (boolean legacy : new boolean[]{false, true}) {
            f.clear();
            final Object asyncKey = new Object();
            Map<String, Object> a = scenarioAfter(() -> http().serverAsync(asyncKey), "sseFailure", legacy,
                legacy ? 2 : 1);
            assertEquals("legacy=" + legacy, Boolean.TRUE, a.get("sameFailure"));
            assertEquals("legacy=" + legacy, 1L, a.get("http.response.stream.events"));
            assertEquals("legacy=" + legacy, "disconnect", a.get("http.response.stream.close"));
            assertEquals("legacy=" + legacy, "abort", a.get("zorka.http.async.outcome"));
        }
    }

    @Test
    public void ioExceptionOfASendOfAnObjectIsASendFailure() {
        final Object emitter = emitter();
        final Throwable[] thrown = new Throwable[1];
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "initialize", new TestHandler(1)));
            thrown[0] = invoke(emitter, "send", (Object) "line\n");
        });

        assertTrue(thrown[0] instanceof IOException);
        assertEquals(1L, a.get("http.response.stream.events"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
    }

    /**
     * {@code SseEmitter} overrides {@code send(Object, MediaType)} through {@code send(Set)}: its override is not
     * hooked (only its own class is instrumented here, so a hooked override would be the only count).
     */
    @Test
    public void sseEmitterOverrideIsNotHooked() {
        final Object sse = f.instantiate("org.springframework.web.servlet.mvc.method.annotation.SseEmitter");
        Map<String, Object> a = request(() -> {
            assertNotNull(http().serverStream(sse));
            assertNull(invoke(sse, "send", "x", null));
        });

        assertEquals(0L, a.get("http.response.stream.events"));
    }

    /** Runs a {@code MvcStreamScenarios} method, all emitter classes instrumented together, after {@code first}. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> scenarioAfter(Runnable first, final String method, final Object... args) {
        final TransformingLoader app = new TransformingLoader(f.fixture().agent(),
            "org.springframework.web.servlet.mvc.method.annotation.", "com.example.mvcstream.");
        final Object[] ret = new Object[1];
        Map<String, Object> a = request(() -> {
            first.run();
            ret[0] = app.call("com.example.mvcstream.MvcStreamScenarios", method, args);
        });
        ((Map<String, Object>) ret[0]).putAll(a);
        return (Map<String, Object>) ret[0];
    }

    private Map<String, Object> scenario(String method, Object... args) {
        return scenarioAfter(() -> { }, method, args);
    }

    /** One SSE event ({@code "id:N\ndata:"}, {@code "event-N"}, {@code "\n\n"}) for a single-digit N: 19 bytes. */
    private static final long SSE_EVENT = 10L + 7L + 2L;

    /** 6.0.14 on: {@code send(SseEventBuilder)} sends the parts in one {@code send(Set)}: one event each. */
    @Test
    public void sseEventIsOneEventEarlyOrLate() {
        Map<String, Object> a = scenario("sse", false, 1, 2);
        assertEquals("replay, then two events", 3, a.get("writes"));
        assertEquals(3L, a.get("http.response.stream.events"));
        assertEquals(3L * SSE_EVENT, a.get("http.response.stream.size"));
    }

    /**
     * 6.0.0 to 6.0.8: {@code send(SseEventBuilder)} sends each part through {@code ResponseBodyEmitter.send(Object,
     * MediaType)}, which goes through {@code sendInternal(Object, MediaType)}: still one event per SSE event, the
     * early one counted once (its replay goes through {@code sendInternal(Object, MediaType)} only).
     */
    @Test
    public void sseEventIsOneEventOnTheSpring600CallGraph() {
        Map<String, Object> a = scenario("sse", true, 1, 2);
        assertEquals("three parts replayed, then two events of three", 9, a.get("writes"));
        assertEquals(3L, a.get("http.response.stream.events"));
        assertEquals(3L * SSE_EVENT, a.get("http.response.stream.size"));
    }

    @Test
    public void sseSendOfAnObjectIsOneEventOnTheSpring600CallGraph() {
        Map<String, Object> a = scenario("sseObject", true);
        assertEquals(1L, a.get("http.response.stream.events"));
        assertEquals(5L + 5L + 2L, a.get("http.response.stream.size"));
    }

    /** {@code send(List)} is one event on either call graph, early (replayed) or late. */
    @Test
    public void sendOfACollectionIsOneEventOnEitherCallGraph() {
        for (boolean legacy : new boolean[]{false, true}) {
            f.clear();
            Map<String, Object> a = scenario("collection", legacy);
            assertEquals("legacy=" + legacy, 2L, a.get("http.response.stream.events"));
        }
    }

    @Test
    public void ioExceptionOfASendGivesCloseDisconnect() {
        final Object emitter = emitter();
        final Throwable[] thrown = new Throwable[1];
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "initialize", new TestHandler(2)));
            assertNull(invoke(emitter, "send", (Object) "one"));
            thrown[0] = invoke(emitter, "send", (Object) "two");
        });

        assertTrue(thrown[0] instanceof IOException);
        assertEquals("disconnect", a.get("http.response.stream.close"));
        assertEquals(2L, a.get("http.response.stream.events"));
        assertEquals(1L, f.zabbix("http.server.stream.calls[GET,(unmatched),disconnect]"));
    }

    /** Handler whose writes fail with the given exception. */
    static final class ThrowingHandler implements Handler {
        final Exception failure;

        ThrowingHandler(Exception failure) {
            this.failure = failure;
        }

        @Override
        public void send(Set<DataWithMediaType> items) throws IOException {
            fail();
        }

        @Override
        public void send(Object data, org.springframework.http.MediaType mediaType) throws IOException {
            fail();
        }

        private void fail() throws IOException {
            if (failure instanceof IOException) {
                throw (IOException) failure;
            }
            throw (RuntimeException) failure;
        }
    }

    private static Map<String, Object> asyncEnd(Object key) {
        Map<String, Object> rec = new java.util.HashMap<String, Object>();
        rec.put("K", key);
        rec.put("ST", 200);
        return rec;
    }

    /** Spec § End of a stream: the first IOException of a send ends the async request (outcome abort), once. */
    @Test
    public void ioExceptionOfASendEndsTheAsyncRequestOnce() {
        final Object emitter = emitter();
        final Object asyncKey = new Object();
        final Throwable[] thrown = new Throwable[3];
        Map<String, Object> a = request(() -> {
            http().serverAsync(asyncKey);
            assertNull(invoke(emitter, "initialize", new ThrowingHandler(new IOException("Broken pipe"))));
            thrown[0] = invoke(emitter, "send", (Object) "line\n");
            thrown[1] = invoke(emitter, "send", parts("data:", "x"));
            thrown[2] = invoke(emitter, "send", (Object) "again\n");
        });
        http().serverAsyncEnd("K", "ST", null).process(asyncEnd(asyncKey));

        for (Throwable t : thrown) {
            assertTrue(String.valueOf(t), t instanceof IOException);
        }
        assertEquals("abort", a.get("zorka.http.async.outcome"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
        assertEquals("java.io.IOException", a.get("error.type"));
        assertEquals(1L, f.zabbix("http.server.stream.calls[GET,(unmatched),disconnect]"));
        assertEquals(1L, f.zabbix("http.server.stream.calls[]"));
        assertEquals(1, f.spans().size());
        assertEquals(0L, http().activeRequests());
    }

    @Test
    public void otherFailureOfASendDoesNotEndTheRequest() {
        final Object emitter = emitter();
        final Object asyncKey = new Object();
        Object servlet = f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
            http().serverAsync(asyncKey);
            assertNull(invoke(emitter, "initialize", new ThrowingHandler(new IllegalStateException("bad"))));
            assertTrue(invoke(emitter, "send", (Object) "line\n") instanceof IllegalStateException);
        });
        f.clear();
        ((javax.servlet.Servlet) servlet).service(new MvcRequest("GET", "/stream"), new MvcResponse());
        assertEquals("still open", 1L, http().activeRequests());
        assertEquals(0L, f.zabbix("http.server.stream.calls[]"));

        http().serverAsyncEnd("K", "ST", null).process(asyncEnd(asyncKey));
        assertEquals(1L, f.zabbix("http.server.stream.calls[GET,(unmatched),complete]"));
        assertEquals(0L, http().activeRequests());
    }

    @Test
    public void ioExceptionInTheReplayOfEarlySendsIsAFailedSend() {
        final Object emitter = emitter();
        final Throwable[] thrown = new Throwable[1];
        Map<String, Object> a = request(() -> {
            assertNull(invoke(emitter, "send", (Object) "early"));
            thrown[0] = invoke(emitter, "initialize", new TestHandler(1));
        });

        assertTrue(thrown[0] instanceof IOException);
        assertEquals(1L, a.get("http.response.stream.events"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
    }

    @Test
    public void emitterOutsideAnyRequestRecordsNothing() {
        Object emitter = emitter();
        f.clear();
        assertNull(invoke(emitter, "initialize", new TestHandler(0)));
        assertNull(invoke(emitter, "send", (Object) "x".getBytes(StandardCharsets.UTF_8)));

        assertTrue(f.spans().isEmpty());
        assertNull(http().stream(emitter));
        assertEquals(0L, f.zabbix("http.server.stream.calls[]"));
    }
}
