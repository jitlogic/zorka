package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.SpyProcessor;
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/** Header copy processor of {@code jvm.httpclient.trace}, without instrumentation. */
public class JvmModuleSmokeUnitTest {

    /** Stands in for {@code sun.net.www.MessageHeader}. */
    public static class Headers {
        final List<String> added = new ArrayList<String>();

        public void add(String k, String v) {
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
        rec.put("x-b3-traceid", "abc");
        rec.put("unrelated", "zzz");
        return rec;
    }

    @Test
    public void copiesTraceHeadersIntoTheConnectionWithDtrace() throws Exception {
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        conn.setRequestProperty("Accept", "text/plain");
        SpyProcessor p = JvmModule.httpClientHeaders(DynImpl.instance(), true);

        Map<String, Object> rec = p.process(record(conn));

        assertEquals(conn.getRequestProperties(), rec.get("HDR_OUT"));
        assertEquals(Collections.singletonList("x-b3-traceid=abc"), conn.requests.added);
        assertEquals(Collections.singletonList("x-b3-traceid=abc"), conn.userHeaders.added);
    }

    @Test
    public void copiesNothingWithoutDtrace() throws Exception {
        FakeHttpURLConnection conn = new FakeHttpURLConnection();
        SpyProcessor p = JvmModule.httpClientHeaders(DynImpl.instance(), false);

        Map<String, Object> rec = p.process(record(conn));

        assertNotNull(rec.get("HDR_OUT"));
        assertEquals(Collections.emptyList(), conn.requests.added);
        assertEquals(Collections.emptyList(), conn.userHeaders.added);
    }

    @Test
    public void connectionWithoutTheFieldsIsLeftAlone() throws Exception {
        PlainHttpURLConnection conn = new PlainHttpURLConnection();
        SpyProcessor p = JvmModule.httpClientHeaders(DynImpl.instance(), true);
        Map<String, Object> in = record(conn);

        Map<String, Object> rec = p.process(in);

        assertSame(in, rec);
        assertNotNull(rec.get("HDR_OUT"));
    }

    @Test
    public void recordWithoutConnectionPassesUnchanged() {
        SpyProcessor p = JvmModule.httpClientHeaders(DynImpl.instance(), true);
        Map<String, Object> in = record("not a connection");

        assertSame(in, p.process(in));
        assertEquals(null, in.get("HDR_OUT"));
    }
}
