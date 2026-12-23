package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Keyed client requests: an Async Span begun on one thread and ended on another, counted once. */
public class HttpAsyncClientUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = f.clientSpans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    private TraceRecord serverSpan() {
        for (TraceRecord r : f.submitted()) {
            if ("SERVER".equals(f.attrs(r).get("span.kind"))) {
                return r;
            }
        }
        throw new AssertionError("no server span in " + f.submitted());
    }

    private static long overflows() {
        return AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
    }

    private static void onThread(Runnable r) throws InterruptedException {
        Thread t = new Thread(r);
        t.start();
        t.join();
    }

    @Test
    public void beginOnOneThreadAndEndOnAnotherIsOneAsyncChildSpan() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        final Map<String, String> carrier = new HashMap<String, String>();
        f.server(() -> f.begin(key, "http://svc:81/a?q=secret", carrier));
        assertTrue(f.clientSpans().isEmpty());

        onThread(() -> {
            f.resends(key, 1);
            f.end(key, 503, null);
        });

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals(attrs.toString(), "http://svc:81/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(81, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("503", attrs.get("error.type"));
        assertEquals("http", f.fixture.symbols().symbolName(span.getMarker().getTraceId()));
        TraceRecord server = serverSpan();
        assertEquals("child of the begin thread's Span", server.getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
        assertEquals("the carrier names the Async Span",
            span.getMarker().getDstate().getSpanIdHex(), carrier.get("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,503]"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc,503]"));
    }

    @Test
    public void anExceptionIsTheErrorType() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        f.server(() -> f.begin(key, "http://svc/a", null));
        onThread(() -> f.end(key, null, new IOException("refused")));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("java.io.IOException", attrs.get("error.type"));
        assertEquals("refused", attrs.get("exception.message"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc]"));
    }

    @Test
    public void aSecondEndChangesNothingAndASecondBeginOpensNothing() {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        f.server(() -> {
            f.begin(key, "http://svc/a", null);
            f.status(key, 200);
            f.end(key, null, null);
            f.end(key, 500, new IOException("late"));
            f.begin(key, "http://svc/a", null);
            f.end(key, 404, null);
        });

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void theMetricCountsOnceAlsoWithTheTracerOff() {
        f = new KeyedClientFixture(false);
        Object key = new Object();
        f.begin(key, "http://svc/a", null);
        f.end(key, 200, null);
        f.end(key, 200, null);

        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void aFullRegistryDropsEndedRequestsBeforeRefusingANewKey() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> {
            f.begin(a, "http://svc/a", null);
            f.end(a, 200, null);
            KeyedClientFixture.pastGrace(f.http, a);
            f.begin(b, "http://svc/b", null);
            f.end(b, 201, null);
        });

        assertEquals(f.clientSpans().toString(), 2, f.clientSpans().size());
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,201]"));
    }

    @Test
    public void aLateBeginWithinTheGraceOpensNothingInAFullRegistry() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> {
            f.begin(a, "http://svc/a", null);
            f.end(a, 200, null);
            f.begin(b, "http://svc/b", null);
            f.end(b, 201, null);
            f.begin(a, "http://svc/a", null);
            f.end(a, 200, null);
        });

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aFullRegistryStillRefusesANewKeyWhileItsRequestsAreOpen() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> {
            f.begin(a, "http://svc/a", null);
            f.begin(b, "http://svc/b", null);
            f.end(b, 201, null);
            f.end(a, 200, null);
        });

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(0L, f.zabbix("http.client.calls[GET,svc,201]"));
    }

    @Test
    public void aRequestRefusedByAFullRegistryIsOneAsyncOverflow() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> {
            f.begin(a, "http://svc/a", null);
            long before = overflows();
            f.begin(a, "http://svc/a", null);
            assertEquals("a repeated begin loses nothing", before, overflows());
            f.begin(b, "http://svc/b", null);
            assertEquals("the refused request", before + 1, overflows());
            f.end(b, 201, null);
            f.end(a, 200, null);
            assertEquals("no end counts", before + 1, overflows());
        });
    }

    @Test
    public void aRequestRefusedWithTheTracerOffIsOneAsyncOverflow() {
        f = new KeyedClientFixture(false, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.begin(a, "http://svc/a", null);
        long before = overflows();
        f.begin(b, "http://svc/b", null);

        assertEquals("the metric call is lost", before + 1, overflows());
        f.end(a, 200, null);
    }

    @Test
    public void anExpiredRequestRecordsNoMetric() throws Exception {
        f = new KeyedClientFixture(true, "tracer.async.timeout", "1");
        Object key = new Object();
        f.server(() -> f.begin(key, "http://svc/a", null));
        Thread.sleep(20);
        f.end(key, 200, null);

        assertEquals(0L, f.zabbix("http.client.calls[]"));
        assertTrue(f.clientSpans().isEmpty());
    }

    @Test
    public void injectClaimedOnAKeyedRequestWritesItsContextAndKeepsTheAppsOne() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        final Map<String, String> attempt = new HashMap<String, String>();
        final Map<String, String> app = new HashMap<String, String>();
        app.put("traceparent", APP);
        f.server(() -> f.begin(key, "http://svc/a", null));
        onThread(() -> {
            f.inject(key, attempt);
            f.inject(key, app);
            f.end(key, 200, null);
        });

        TraceRecord span = onlyClientSpan();
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), attempt.get("traceparent").split("-")[2]);
        assertEquals(1, app.size());
        assertEquals(APP, app.get("traceparent"));
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", f.attrs(span).get("zorka.links"));
    }

    @Test
    public void attemptsOfAKeyedRequestFromTwoThreadsGiveTheResendCount() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        f.server(() -> f.begin(key, "http://svc/a", null));
        onThread(() -> f.attempt(key));
        onThread(() -> {
            f.attempt(key);
            f.end(key, 200, null);
        });
        f.attempt(key);

        assertEquals("one attempt less than made", 1, f.attrs(onlyClientSpan()).get("http.request.resend_count"));
    }

    @Test
    public void oneAttemptIsNoResend() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        f.server(() -> f.begin(key, "http://svc/a", null));
        onThread(() -> {
            f.attempt(key);
            f.end(key, 200, null);
        });

        assertNull(f.attrs(onlyClientSpan()).get("http.request.resend_count"));
    }

    @Test
    public void anAttemptOnAClaimedKeyCountsOnTheOuterRequest() {
        f = new KeyedClientFixture(true);
        final Object conn = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.begin(conn, "http://svc/a", null);
            f.attempt(conn);
            f.attempt(conn);
            return 200;
        }));

        assertEquals(1, f.attrs(onlyClientSpan()).get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void injectIfAbsentWritesIntoAnEmptyCarrierAndLeavesOneWithAContextUnlinked() throws Exception {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        final Map<String, String> empty = new HashMap<String, String>();
        final Map<String, String> app = new HashMap<String, String>();
        app.put("traceparent", APP);
        f.server(() -> f.begin(key, "http://svc/a", null));
        onThread(() -> {
            f.injectAbsent(key, empty);
            f.injectAbsent(key, app);
            f.end(key, 200, null);
        });

        TraceRecord span = onlyClientSpan();
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), empty.get("traceparent").split("-")[2]);
        assertEquals(APP, app.get("traceparent"));
        assertEquals(1, app.size());
        assertNull("no link: the context is the caller's copy of ours", f.attrs(span).get("zorka.links"));
    }

    @Test
    public void injectIfAbsentOnAClaimedKeyWritesTheCapturedHeadersUnlessTheCarrierHasAContext() {
        f = new KeyedClientFixture(true);
        final Object exchange = new Object();
        final Map<String, String> req = new HashMap<String, String>();
        final Map<String, String> attempt = new HashMap<String, String>();
        final Map<String, String> app = new HashMap<String, String>();
        app.put("traceparent", APP);
        f.server(() -> f.deferred(req, "http://svc/d", () -> {
            f.begin(exchange, "http://svc/d", null);
            f.injectAbsent(exchange, attempt);
            f.injectAbsent(exchange, app);
            return 200;
        }));

        TraceRecord span = onlyClientSpan();
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), attempt.get("traceparent").split("-")[2]);
        assertEquals(1, app.size());
        assertEquals(APP, app.get("traceparent"));
        assertNull("no link", f.attrs(span).get("zorka.links"));
    }

    @Test
    public void withDistributedTracingOffTheSpanKindIsStillSet() throws Exception {
        f = new KeyedClientFixture(true, "tracer.distributed", "no");
        final Object key = new Object();
        Map<String, String> carrier = new HashMap<String, String>();
        f.server(() -> f.begin(key, "http://svc/a", carrier));
        onThread(() -> f.end(key, 200, null));

        onlyClientSpan();
        assertTrue(carrier.isEmpty());
    }

    @Test
    public void endsFromTwoThreadsAtOnceCountOnce() throws Exception {
        f = new KeyedClientFixture(false);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            for (int i = 0; i < 200; i++) {
                final Object key = new Object();
                f.begin(key, "http://svc/a", null);
                Callable<Void> end = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    f.end(key, 200, null);
                    return null;
                };
                Future<Void> a = pool.submit(end), b = pool.submit(end);
                a.get(10, TimeUnit.SECONDS);
                b.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(200L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anUncountedWireBeginCountsOnlyTheAttemptsOfItsClaimedKey() {
        f = new KeyedClientFixture(true);
        final Object call = new Object();
        f.server(() -> f.uncounted(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(call);
            f.attempt(call);
            f.attempt(call);
            return 200;
        }));

        assertEquals(1, f.attrs(onlyClientSpan()).get("http.request.resend_count"));
    }

    @Test
    public void anUncountedWireBeginWithOneAttemptHasNoResendCount() {
        f = new KeyedClientFixture(true);
        final Object call = new Object();
        f.server(() -> f.uncounted(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(call);
            f.attempt(call);
            return 200;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
    }

    @Test
    public void anUncountedWireCallUnderAnOuterRequestAddsNoAttemptOfItsOwn() {
        f = new KeyedClientFixture(true);
        final Object call = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> f.uncounted(
            new HashMap<String, String>(), "http://svc/a", () -> {
                f.claim(call);
                f.attempt(call);
                f.attempt(call);
                return 200;
            })));

        assertEquals(1, f.attrs(onlyClientSpan()).get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }
    @Test
    public void aCoveredThreadBeginsInjectsRecordsAndClaimsNothing() {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        final Map<String, String> carrier = new HashMap<String, String>();
        f.server(() -> f.cover(() -> {
            f.begin(key, "http://svc/a", carrier);
            f.attempt(key);
            f.inject(key, carrier);
            f.claim(key);
            f.end(key, 200, null);
            f.outer(carrier, "http://svc/b", () -> 200);
            f.uncounted(carrier, "http://svc/c", () -> 200);
            return null;
        }));

        assertTrue(f.clientSpans().toString(), f.clientSpans().isEmpty());
        assertTrue(carrier.toString(), carrier.isEmpty());
        assertFalse(f.http.clientClaimed(key));
        assertEquals(0L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aCoverHidesAnOuterRequestAndGivesItBack() {
        f = new KeyedClientFixture(true);
        final Object covered = new Object(), after = new Object();
        final Map<String, String> coveredCarrier = new HashMap<String, String>();
        final Map<String, String> afterCarrier = new HashMap<String, String>();
        f.server(() -> f.bare(() -> {
            f.cover(() -> {
                f.begin(covered, "http://db/a", coveredCarrier);
                f.inject(covered, coveredCarrier);
                return null;
            });
            f.begin(after, "http://svc/a", afterCarrier);
            assertFalse(f.http.clientClaimed(covered));
            assertTrue(f.http.clientClaimed(after));
            return null;
        }));

        assertTrue(coveredCarrier.toString(), coveredCarrier.isEmpty());
        assertTrue(afterCarrier.toString(), afterCarrier.containsKey("traceparent"));
        assertEquals("svc", f.attrs(onlyClientSpan()).get("server.address"));
    }

    @Test
    public void nestedCoversAndAThrowingBodyLeaveTheThreadUncovered() {
        f = new KeyedClientFixture(true);
        final Object inner = new Object(), between = new Object(), after = new Object();
        f.server(() -> {
            try {
                f.cover(() -> {
                    f.cover(() -> {
                        f.begin(inner, "http://svc/inner", null);
                        return null;
                    });
                    f.begin(between, "http://svc/between", null);
                    throw new IllegalArgumentException("boom");
                });
                fail();
            } catch (IllegalArgumentException e) {
                assertFalse("the thread has no client request left", f.http.clientActive());
            }
            f.begin(after, "http://svc/after", null);
            f.end(after, 200, null);
        });

        assertEquals("http://svc/after", f.attrs(onlyClientSpan()).get("url.full"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }
}
