package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.slf4j.impl.ZorkaLogLevel;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNull;

/** {@code SUN_HTTP_CLIENT_CONNECT} (Probe Group {@code http.client}): the carrier, and the chain on fake connections. */
public class JvmModuleSmokeUnitTest {

    /** Stands in for {@code sun.net.www.MessageHeader}. */
    public static class Headers {
        final List<String> added = new ArrayList<String>();
        boolean readOnly;
        int writes;

        public void add(String k, String v) {
            writes++;
            if (readOnly) {
                throw new IllegalStateException("Already connected");
            }
            added.add(k + "=" + v);
        }
    }

    /** Has the JDK-internal fields the processor writes to. */
    static class FakeHttpURLConnection extends HttpURLConnection {
        private final Headers requests = new Headers();
        private final Headers userHeaders = new Headers();

        FakeHttpURLConnection() throws IOException {
            super(new URL("http://localhost/x"));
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
    }

    /** Lacks those fields. */
    static class PlainHttpURLConnection extends HttpURLConnection {
        PlainHttpURLConnection() throws IOException {
            super(new URL("http://localhost/x"));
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
    }

    private static Map<String, Object> record(Object conn) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", conn);
        rec.put("unrelated", "zzz");
        return rec;
    }

    private static DTraceContext dtraceContext() {
        return new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_ZIPKIN);
    }

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(boolean dtrace) {
        fixture = InstrumentFixture.builder().tracer(true).dtrace(dtrace).modules("jvm")
            .prop(ReadOnlyCarriers.DEBUG_LOG, "DEBUG").start();
        return fixture;
    }

    @Test
    public void carrierReadsRequestPropertyAndWritesTheInternalHeaderFields() throws Exception {
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        conn.setRequestProperty("Traceparent", "tp");
        JvmModule.HttpUrlConnectionCarrier carrier = new JvmModule.HttpUrlConnectionCarrier(DynImpl.instance());

        carrier.set(conn, "x-b3-traceid", "abc");

        assertEquals("tp", carrier.get(conn, "traceparent"));
        assertEquals(null, carrier.get(conn, "b3"));
        assertEquals(Collections.singletonList("x-b3-traceid=abc"), conn.requests.added);
        assertEquals(Collections.singletonList("x-b3-traceid=abc"), conn.userHeaders.added);
    }

    @Test
    public void connectionWithoutTheFieldsIsLeftAlone() throws Exception {
        PlainHttpURLConnection conn = new PlainHttpURLConnection();

        new JvmModule.HttpUrlConnectionCarrier(DynImpl.instance()).set(conn, "x-b3-traceid", "abc"); // no exception
        assertEquals(null, conn.getRequestProperty("x-b3-traceid"));
    }

    @Test
    public void chainWritesContextToAnEmptyConnection() throws Exception {
        start(true);
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        Map<String, Object> rec = record(conn);
        rec.put("DTRACE", dtraceContext());

        fixture.run("SUN_HTTP_CLIENT_CONNECT", rec, SpyLib.ON_ENTER);

        List<String> expected = new ArrayList<String>();
        for (Map.Entry<String, String> e : ContextHeaders.expected(rec).entrySet()) {
            expected.add(e.getKey() + "=" + e.getValue());
        }
        assertEquals(expected.toString(), 3, expected.size()); // traceid, spanid, parentspanid
        assertEquals(expected, conn.requests.added);
        assertEquals(expected, conn.userHeaders.added);
        assertEquals("CLIENT", fixture.traceAttrs().get("span.kind"));
    }

    @Test
    public void chainKeepsAnExistingTraceparentAndLinksIt() throws Exception {
        start(true);
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        conn.setRequestProperty("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        Map<String, Object> rec = record(conn);
        rec.put("DTRACE", dtraceContext());

        fixture.run("SUN_HTTP_CLIENT_CONNECT", rec, SpyLib.ON_ENTER);

        assertEquals(Collections.emptyList(), conn.requests.added);
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void chainSkipsAConnectionThatCannotBeWrittenWithOneDebugLineAndNoAgentError() throws Exception {
        start(true);
        final FakeHttpURLConnection conn = new FakeHttpURLConnection();
        conn.requests.readOnly = true;

        ReadOnlyCarriers.assertSkipped(fixture, "SUN_HTTP_CLIENT_CONNECT", () -> {
            Map<String, Object> rec = record(conn);
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, () -> conn.requests.writes);

        assertEquals(Collections.emptyList(), conn.userHeaders.added);
    }

    @Test
    public void chainWritesNothingWithoutDtrace() throws Exception {
        start(false);
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        Map<String, Object> rec = record(conn);
        rec.put("DTRACE", dtraceContext());

        fixture.run("SUN_HTTP_CLIENT_CONNECT", rec, SpyLib.ON_ENTER);

        assertEquals(Collections.emptyList(), conn.requests.added);
    }

    @Test
    public void urlFullHasNoUserinfoQueryOrFragment() throws Exception {
        start(false);
        HttpURLConnection conn = new PlainHttpURLConnection() {
            @Override
            public URL getURL() {
                try {
                    return new URL("http://u:p@localhost:81/x?q=SECRET#f");
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        fixture.run("SUN_HTTP_CLIENT_CONNECT", record(conn), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals("http://localhost:81/x", fixture.traceAttrs().get("url.full"));
    }

    @Test
    public void onByDefaultAndOffWithTheClientGroup() {
        start(false);
        assertNotNull(fixture.sdefs().get("SUN_HTTP_CLIENT_CONNECT"));
        fixture.close();
        fixture = InstrumentFixture.builder().tracer(true).modules("jvm").prop("http.client.instrument", "no").start();
        assertNull(fixture.sdefs().get("SUN_HTTP_CLIENT_CONNECT"));
        assertFalse("jvm does not load http", fixture.createdModules().contains("http"));
    }

    @Test
    public void obsoleteSwitchWarns() {
        try (LogCapture log = LogCapture.start()) {
            fixture = InstrumentFixture.builder().tracer(true).modules("jvm").prop("jvm.httpclient.trace", "yes")
                .start();
            int n = 0;
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("'jvm.httpclient.trace'") && l.contains("http.client.instrument")) {
                    n++;
                }
            }
            assertEquals(1, n);
        }
    }

    @Test
    public void chainRecordsTheClientSpanUnderOtelNames() throws Exception {
        start(false);
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        conn.setRequestProperty("X-Foo", "Bar");
        conn.setRequestProperty("Authorization", "Bearer SECRET");
        Map<String, Object> rec = record(conn);
        rec.put("STATUS", 200);

        fixture.run("SUN_HTTP_CLIENT_CONNECT", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("http://localhost/x", attrs.get("url.full"));
        assertEquals("localhost", attrs.get("server.address"));
        assertEquals("the default port of the scheme", 80, ((Number) attrs.get("server.port")).intValue());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("GET", attrs.get("http.request.method"));
        for (String k : attrs.keySet()) {
            assertFalse("no header copy: " + k, k.startsWith("http.request.header."));
        }
        for (String k : new String[]{"http.url", "http.path", "http.status_code", "http.method"}) {
            assertFalse(k, attrs.containsKey(k));
        }
    }
}
