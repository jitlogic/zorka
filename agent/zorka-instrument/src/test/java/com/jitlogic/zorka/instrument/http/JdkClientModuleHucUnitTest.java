package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The {@code HttpURLConnection} Probes of {@code http/jdk-client} through the real submitter and guard
 * ({@link NestedCalls}; tests cannot transform JDK classes), on a {@code java.net.HttpURLConnection} subclass.
 */
public class JdkClientModuleHucUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    /** A connection whose {@code responseCode} the test sets, as {@code getInputStream} does. */
    static final class Conn extends HttpURLConnection {
        Conn(String url) throws IOException {
            super(new URL(url));
        }

        void code(int code) {
            responseCode = code;
        }

        @Override
        public void disconnect() {
        }

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public void connect() {
        }

        /** Request properties set, kept readable after the connection is made. */
        final Map<String, String> sent = new java.util.HashMap<String, String>();

        /** As a real connect does: request properties can no longer be set or read. */
        void markConnected() {
            connected = true;
        }

        @Override
        public void setRequestProperty(String key, String value) {
            super.setRequestProperty(key, value);
            sent.put(key, value);
        }
    }

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "http/jdk-client", "http/spring-client"}, props);
    }

    private Object hook(String sdef, String method, Conn c, NestedCalls.Body body) {
        return f.call(sdef, JdkClientModule.HUC, method, new Object[]{c}, body);
    }

    private void connect(Conn c) {
        hook("JDK_HUC_BEGIN", "connect", c, null);
    }

    /** Outermost {@code getInputStream}: connects, optionally follows a redirect, re-enters itself, sets the code. */
    private Object read(final Conn c, final int code, final boolean redirect) {
        return hook("JDK_HUC_INPUT", "getInputStream", c, () -> {
            connect(c);
            if (redirect) {
                f.call("JDK_HUC_REDIRECT", JdkClientModule.HUC, "followRedirect0", new Object[]{c}, () -> true);
                connect(c);
            }
            c.code(code);
            // getResponseCode() calls getInputStream() again: an inner frame of the guard
            hook("JDK_HUC_INPUT", "getInputStream", c, null);
            if (code >= 400) {
                throw new FileNotFoundException(c.getURL().toString());
            }
            return new ByteArrayInputStream(new byte[0]);
        });
    }

    private TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = f.clientSpans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    @Test
    public void aStandaloneConnectionIsOneAsyncSpanWithTheInjectedContext() throws Exception {
        start();
        final Conn c = new Conn("http://user:pw@svc:8080/a?k=secret");
        f.server(() -> assertTrue(read(c, 200, false) instanceof InputStream));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(8080, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("error.type"));
        assertEquals("injected at the first begin", span.getMarker().getDstate().getSpanIdHex(),
            c.getRequestProperty("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void theHttpsDelegateConnectIsABeginPoint() {
        start();
        boolean found = false;
        for (SpyMatcher m : f.fixture.sdefs().get("JDK_HUC_BEGIN").getMatcherSet().getMatchers()) {
            found |= m.getClassPattern().matcher(JdkClientModule.HUCS).matches()
                && m.getMethodPattern().matcher("connect").matches()
                && m.getSignaturePattern().matcher("()V").matches();
        }
        assertTrue("JDK_HUC_BEGIN matches " + JdkClientModule.HUCS + ".connect()", found);
    }

    @Test
    public void anExplicitHttpsConnectInjectsBeforeTheConnectionIsMade() throws Exception {
        start();
        final Conn c = new Conn("https://svc/a");
        f.server(() -> {
            f.call("JDK_HUC_BEGIN", JdkClientModule.HUCS, "connect", new Object[]{c}, () -> {
                c.markConnected();
                return null;
            });
            read(c, 200, false);
        });

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("https://svc/a", attrs.get("url.full"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("injected at the https connect", span.getMarker().getDstate().getSpanIdHex(),
            c.sent.get("traceparent").split("-")[2]);
    }

    @Test
    public void a404ThroughFileNotFoundIsTheErrorTypeWithoutAnException() throws Exception {
        start();
        final Conn c = new Conn("http://svc/missing");
        f.server(() -> {
            try {
                read(c, 404, false);
                fail();
            } catch (IllegalStateException e) {
                assertTrue(e.getCause() instanceof FileNotFoundException);
            }
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("404", attrs.get("http.response.status_code"));
        assertEquals("404", attrs.get("error.type"));
        assertNull(attrs.get("exception.message"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc,404]"));
    }

    @Test
    public void aFollowedRedirectIsOneResend() throws Exception {
        start();
        final Conn c = new Conn("http://svc/redirect");
        f.server(() -> read(c, 200, true));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void readsAfterTheEndAndDisconnectCountNothing() throws Exception {
        start();
        final Conn c = new Conn("http://svc/a");
        f.server(() -> {
            read(c, 200, false);
            read(c, 200, false);
            hook("JDK_HUC_DISCONNECT", "disconnect", c, null);
        });

        onlyClientSpan();
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void disconnectEndsAConnectionNeverRead() throws Exception {
        start();
        final Conn c = new Conn("http://svc/a");
        c.setRequestMethod("POST");
        f.server(() -> {
            hook("JDK_HUC_BEGIN", "getOutputStream", c, null);
            hook("JDK_HUC_DISCONNECT", "disconnect", c, null);
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals(1L, f.zabbix("http.client.calls[POST,svc]"));
    }

    @Test
    public void anAppSetTraceparentIsKeptAndLinked() throws Exception {
        start("tracer.propagation", "w3c");
        final Conn c = new Conn("http://svc/a");
        c.setRequestProperty("traceparent", APP);
        f.server(() -> read(c, 200, false));

        assertEquals(APP, c.getRequestProperty("traceparent"));
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", f.attrs(onlyClientSpan()).get("zorka.links"));
    }

    @Test
    public void anAppSetTracestateIsKept() throws Exception {
        start("tracer.propagation", "w3c");
        for (String app : new String[]{null, "app=1"}) {
            final Conn c = new Conn("http://svc/a");
            if (app != null) {
                c.setRequestProperty("tracestate", app);
            }
            f.server(KeyedClientFixture.UPSTREAM, () -> read(c, 200, false));

            assertEquals(app != null ? app : "up=1", c.getRequestProperty("tracestate"));
            assertNotNull(c.getRequestProperty("traceparent"));
        }
    }

    /** {@code SPRING_WEB_HTTP_CLIENT} with a Simple-shaped response, running the body inside {@code execute()}. */
    private void spring(final String url, final NestedCalls.Body body) {
        f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.SimpleClientHttpRequest", "execute",
            new Object[]{new FakeClientRequest(url, new FakeHttpHeaders(), "GET")}, () -> {
                body.run();
                return new SimpleClientHttpResponse();
            });
    }

    @Test
    public void underASpringRequestTheConnectionIsClaimedAndReportsStatusAndRedirects() throws Exception {
        start();
        SimpleClientHttpResponse.ASKED.set(0);
        final Conn c = new Conn("http://svc/redirect");
        f.server(() -> spring("http://svc/redirect", () -> read(c, 200, true)));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("the Spring Span has the wire status", "200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(0, SimpleClientHttpResponse.ASKED.get());
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aClaimedConnectionReadAfterTheSpringRequestEndedOpensNoSpan() throws Exception {
        start();
        final Conn c = new Conn("http://svc/post");
        f.server(() -> {
            spring("http://svc/post", () -> {
                hook("JDK_HUC_BEGIN", "getOutputStream", c, null);
                return null;
            });
            read(c, 201, false);
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertNull("Simple factory with a body: no status", attrs.get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc]"));
    }

    @Test
    public void theGroupSwitchRegistersNoProbe() {
        start("http.client.instrument", "no");
        for (String name : f.fixture.sdefs().keySet()) {
            assertFalse(name, name.startsWith("JDK_") || name.equals("SPRING_WEB_HTTP_CLIENT"));
        }
    }
}
