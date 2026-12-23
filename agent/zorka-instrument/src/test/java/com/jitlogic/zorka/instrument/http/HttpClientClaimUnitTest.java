package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Claimed keys and resends: a wire client's per-request object seen inside an open client request belongs to it,
 * also after it ended; the deferred wire begin captures its context for claimed carriers.
 */
public class HttpClientClaimUnitTest {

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

    @Test
    public void aBeginInsideAnOuterRequestClaimsTheKeyAndOpensNothing() {
        f = new KeyedClientFixture(true);
        final Object conn = new Object();
        Map<String, String> headers = new HashMap<String, String>();

        f.server(() -> f.outer(headers, "http://svc/a", () -> {
            f.begin(conn, "http://svc/a", new HashMap<String, String>());
            assertTrue(f.http.clientClaimed(conn));
            f.end(conn, 200, null);
            return null;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("the status reported through the claimed key", "200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aClaimedKeyUsedAfterTheOuterRequestEndedOpensNothingAndChangesNothing() {
        f = new KeyedClientFixture(true);
        final Object conn = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(conn);
            return 201;
        }));

        f.begin(conn, "http://svc/a", new HashMap<String, String>());
        f.status(conn, 500);
        f.resends(conn, 3);
        f.end(conn, 500, null);

        assertEquals("201", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertTrue(f.http.clientClaimed(conn));
    }

    @Test
    public void resendsOfAClaimedKeyAddToTheOuterRequest() {
        f = new KeyedClientFixture(true);
        final Object conn = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.begin(conn, "http://svc/a", null);
            f.resends(conn, 1);
            f.status(conn, 200);
            return null;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void anOuterRequestWithoutUrlTakesItFromTheFirstClaimedKeyAndCountsTheKeysAsAttempts() {
        f = new KeyedClientFixture(true);
        final Object first = new Object(), second = new Object();
        final Map<String, String> h1 = new HashMap<String, String>(), h2 = new HashMap<String, String>();
        f.server(() -> f.bare(() -> {
            f.begin(first, "http://svc:81/a?secret=1", h1);
            f.begin(first, "http://svc:81/a?secret=1", h1);
            f.end(first, 503, null);
            f.begin(second, "http://other/b", h2);
            f.end(second, 200, null);
            return null;
        }));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:81/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(81, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), h1.get("traceparent").split("-")[2]);
        assertEquals(h1, h2);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void aClaimedKeyThatCountsItsOwnAttemptIsNoResend() {
        f = new KeyedClientFixture(true);
        final Object conn = new Object();
        f.server(() -> f.bare(() -> {
            f.begin(conn, "http://svc/a", null);
            f.attempt(conn);
            f.end(conn, 200, null);
            return null;
        }));

        assertNull(f.attrs(onlyClientSpan()).get("http.request.resend_count"));
    }

    @Test
    public void aRefusedClaimStillGivesTheOuterRequestItsUrl() {
        f = new KeyedClientFixture(true, "tracer.async.max", "0");
        final Object conn = new Object();
        final Map<String, String> headers = new HashMap<String, String>();
        f.server(() -> f.optional(() -> {
            f.begin(conn, "http://svc:81/a", headers);
            assertFalse("the table has no place", f.http.clientClaimed(conn));
            f.end(conn, 200, null);
            return null;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("http://svc:81/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc]"));
    }

    @Test
    public void aRefusedClaimStillGetsTheContextOfTheOuterRequest() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object full = new Object(), conn = new Object();
        final Map<String, String> headers = new HashMap<String, String>();
        f.server(() -> f.bare(() -> {
            f.claim(full);
            f.begin(conn, "http://svc/a", headers);
            assertFalse("the table has no place", f.http.clientClaimed(conn));
            return null;
        }));

        TraceRecord span = onlyClientSpan();
        assertNotNull(headers.toString(), headers.get("traceparent"));
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), headers.get("traceparent").split("-")[2]);
        assertNull(f.attrs(span).get("http.request.resend_count"));
    }

    @Test
    public void aRefusedClaimLeavesACarrierWithATraceContextAsItIs() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object full = new Object(), conn = new Object();
        final Map<String, String> headers = new HashMap<String, String>();
        headers.put("traceparent", APP);
        f.server(() -> f.bare(() -> {
            f.claim(full);
            f.begin(conn, "http://svc/a", headers);
            assertFalse("the table has no place", f.http.clientClaimed(conn));
            return null;
        }));

        assertEquals(java.util.Collections.singletonMap("traceparent", APP), headers);
    }

    @Test
    public void anInjectOnARefusedKeyWritesTheContextOfTheThreadsRequest() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object full = new Object(), exchange = new Object();
        final Map<String, String> req = new HashMap<String, String>(), attempt = new HashMap<String, String>(),
            other = new HashMap<String, String>();
        f.server(() -> f.deferred(req, "http://svc/d", () -> {
            f.claim(full);
            f.begin(exchange, "http://svc/d", null);
            f.inject(exchange, attempt);
            Thread t = new Thread(() -> f.inject(exchange, other));
            t.start();
            t.join();
            return 200;
        }));

        TraceRecord span = onlyClientSpan();
        assertNotNull(attempt.toString(), attempt.get("traceparent"));
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), attempt.get("traceparent").split("-")[2]);
        assertTrue("another thread has no request to take it from: " + other, other.isEmpty());
    }

    @Test
    public void claimsAreBoundedByTracerAsyncMax() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            assertTrue(f.http.claimClientRequest(a));
            assertFalse(f.http.claimClientRequest(b));
            return 200;
        }));

        assertTrue(f.http.clientClaimed(a));
        assertFalse(f.http.clientClaimed(b));
        assertFalse("no claim outside a request", f.http.claimClientRequest(new Object()));
    }

    @Test
    public void refusedClaimsAndAliasesAreNoAsyncOverflow() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(a);
            long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
            f.begin(b, "http://svc/a", null);
            assertFalse(f.http.clientClaimed(b));
            assertFalse(f.http.clientAlias(a, new Object()));
            assertEquals("the open request loses no Span", before,
                AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
            return 200;
        }));
    }

    @Test
    public void aFullRegistryDropsTheClaimsOfEndedRequestsForANewClaim() {
        f = new KeyedClientFixture(true, "tracer.async.max", "1");
        final Object a = new Object(), b = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(a);
            return 200;
        }));
        KeyedClientFixture.pastGrace(f.http, a);
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/b", () -> {
            assertTrue(f.http.claimClientRequest(b));
            return 201;
        }));

        assertTrue(f.http.clientClaimed(b));
        assertFalse(f.http.clientClaimed(a));
    }

    @Test
    public void anOpenRequestKeepsItsClaimsPastTheTimeout() {
        f = new KeyedClientFixture(true, "tracer.async.timeout", "1");
        final Object conn = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(conn);
            Thread.sleep(20);
            assertTrue(f.http.clientClaimed(conn));
            f.status(conn, 503);
            return null;
        }));

        assertEquals("503", f.attrs(onlyClientSpan()).get("http.response.status_code"));
    }

    @Test
    public void claimsExpire() throws Exception {
        f = new KeyedClientFixture(true, "tracer.async.timeout", "1");
        final Object conn = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(conn);
            return 200;
        }));
        Thread.sleep(20);

        assertFalse(f.http.clientClaimed(conn));
        assertEquals(0, f.http.clients().size());
    }

    @Test
    public void aDeferredWireBeginCapturesItsContextForClaimedCarriersOnOtherThreads() throws Exception {
        f = new KeyedClientFixture(true);
        final Object exchange = new Object();
        final Map<String, String> req = new HashMap<String, String>();
        final Map<String, String> attempt1 = new HashMap<String, String>(), attempt2 = new HashMap<String, String>();

        f.server(() -> f.deferred(req, "http://svc/d", () -> {
            f.begin(exchange, "http://svc/d", null);
            Thread t = new Thread(() -> {
                f.inject(exchange, attempt1);
                f.inject(exchange, attempt2);
            });
            t.start();
            t.join();
            return 200;
        }));

        TraceRecord span = onlyClientSpan();
        assertTrue("the request carrier is only read: " + req, req.isEmpty());
        String tp = attempt1.get("traceparent");
        assertNotNull(attempt1.toString(), tp);
        assertEquals("every attempt the same context", attempt1, attempt2);
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), tp.split("-")[2]);
        assertEquals("200", f.attrs(span).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aDeferredWireBeginOnARequestWithTheAppsContextLinksItAndInjectsNothing() {
        f = new KeyedClientFixture(true);
        final Object exchange = new Object();
        final Map<String, String> req = new HashMap<String, String>();
        req.put("traceparent", APP);
        final Map<String, String> attempt = new HashMap<String, String>();
        attempt.put("traceparent", APP);
        final Map<String, String> bare = new HashMap<String, String>();

        f.server(() -> f.deferred(req, "http://svc/d", () -> {
            f.begin(exchange, "http://svc/d", null);
            f.inject(exchange, attempt);
            f.inject(exchange, bare);
            return 200;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", attrs.get("zorka.links"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals(1, attempt.size());
        assertEquals(APP, attempt.get("traceparent"));
        assertTrue("nothing captured, nothing injected: " + bare, bare.isEmpty());
    }

    @Test
    public void aDeferredWireBeginInsideAnOuterRequestIsInnerAndCountsAnAttempt() {
        f = new KeyedClientFixture(true);
        final Map<String, String> req = new HashMap<String, String>();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/o", () -> {
            f.deferred(req, "http://svc/o", () -> 302);
            f.deferred(req, "http://svc/o", () -> 200);
            return null;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertTrue(req.isEmpty());
    }
}
