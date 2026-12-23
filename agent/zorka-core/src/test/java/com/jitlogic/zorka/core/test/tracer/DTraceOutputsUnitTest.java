package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.output.DTraceFormatterZJ;
import com.jitlogic.zorka.core.spy.output.DTraceOutput;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import static com.jitlogic.zorka.core.spy.TracerLib.DFK_SERVER;
import static com.jitlogic.zorka.core.spy.TracerLib.DFM_ZIPKIN;
import static org.junit.Assert.*;
import static com.jitlogic.zorka.common.util.ObjectInspector.get;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

/**
 * Tests all
 */
public class DTraceOutputsUnitTest extends ZorkaFixture {

    private List<PerfTextChunk> results = new ArrayList<PerfTextChunk>();

    private ZorkaSubmitter<PerfTextChunk> rawOutput = new ZorkaSubmitter<PerfTextChunk>() {
        @Override
        public boolean submit(PerfTextChunk item) {
            results.add(item);
            return true;
        }
    };


    private TraceRecord tr1() {
        TraceRecord tr = tr("some.Class", "someMethod", "()V",
                10, 1, 0, 10000L);
        TraceMarker tm = new TraceMarker(tr, sid("HTTP"), 142000000L);
        DTraceContext ds = new DTraceContext(42L, 24L, 44L, 64L,
                14200000L, DFM_ZIPKIN|DFK_SERVER);
        tm.setDstate(ds);
        tr.setMarker(tm);

        tr.setAttr(sid("network.peer.address"), "1.2.3.4");
        tr.setAttr(sid("network.peer.port"), "80");
        tr.setAttr(sid("local.ipv4"), "5.6.7.8");
        tr.setAttr(sid("local.port"), 8080);

        tr.setAttr(sid("url.path"), "/test.jsp");
        tr.setAttr(sid("http.request.method"), "GET");
        tr.setAttr(sid("http.response.status_code"), 200);
        tr.setAttr(sid("http.url"), "/old.jsp");
        tr.setAttr(sid("peer.ipv4"), "9.9.9.9");

        return tr;
    }


    @Test
    public void testSingleZipkinJsonMsg() throws Exception {
        TraceRecord tr = tr1();

        ZorkaSubmitter<SymbolicRecord> out = new DTraceOutput(
                new DTraceFormatterZJ(config, symbols, TracerLib.OPENTRACING_TAGS),
                rawOutput);

        out.submit(tr);

        assertEquals(1, results.size());

        Object json = new JSONReader().read(new String(results.get(0).getData()));

        System.out.println(json);

        assertEquals(tr.getMarker().getDstate().getTraceIdHex(), get(json, "0", "traceId"));
        assertEquals(tr.getMarker().getDstate().getSpanIdHex(), get(json, "0", "id"));
        assertEquals("SERVER", get(json, "0", "kind"));
        assertEquals("1.2.3.4", get(json, "0", "remoteEndpoint", "ipv4"));
        assertEquals((Object) 80L, get(json, "0", "remoteEndpoint", "port"));
        assertEquals("5.6.7.8", get(json, "0", "localEndpoint", "ipv4"));
        assertEquals((Object) 8080L, get(json, "0", "localEndpoint", "port"));
        assertEquals("/test.jsp", get(json, "0", "tags", "url.path"));
        assertEquals("GET", get(json, "0", "tags", "http.request.method"));
        assertEquals("200", get(json, "0", "tags", "http.response.status_code"));
        assertNull(get(json, "0", "tags", "http.url"));
        assertNull(get(json, "0", "tags", "peer.ipv4"));

    }


    /** Formats {@link #tr1()} with one attribute set to {@code value} and returns the one span sent, parsed. */
    private Object sentSpan(String attr, Object value, List<String> tagIncludes) throws Exception {
        results.clear();
        TraceRecord tr = tr1();
        tr.setAttr(sid(attr), value);

        new DTraceOutput(new DTraceFormatterZJ(config, symbols, tagIncludes), rawOutput).submit(tr);

        assertEquals(1, results.size());
        return new JSONReader().read(new String(results.get(0).getData()));
    }


    /** Formats {@link #tr1()} with an unprintable {@code url.path} and returns the tags of the one span sent. */
    private Object tagsWithUnprintablePath(List<String> tagIncludes) throws Exception {
        return get(sentSpan("url.path", new GlueFixtures.Hostile(), tagIncludes), "0", "tags");
    }


    @Test
    public void unprintableListedTagIsSentAsErrorText() throws Exception {
        Object tags = tagsWithUnprintablePath(TracerLib.OPENTRACING_TAGS);

        assertEquals("<ERR: hostile>", get(tags, "url.path"));
        assertEquals("GET", get(tags, "http.request.method"));
        assertEquals("200", get(tags, "http.response.status_code"));
    }


    @Test
    public void unprintableTagMatchedByPatternIsSentAsErrorText() throws Exception {
        Object tags = tagsWithUnprintablePath(
                Arrays.asList("~url.*", "http.request.method", "http.response.status_code"));

        assertEquals("<ERR: hostile>", get(tags, "url.path"));
        assertEquals("GET", get(tags, "http.request.method"));
        assertEquals("200", get(tags, "http.response.status_code"));
    }


    @Test
    public void remotePeerAddressAsInetAddressIsSentAsItsIpv4() throws Exception {
        Object span = sentSpan("network.peer.address",
                InetAddress.getByAddress(new byte[]{1, 2, 3, 4}), TracerLib.OPENTRACING_TAGS);

        assertEquals("1.2.3.4", get(span, "0", "remoteEndpoint", "ipv4"));
        assertEquals((Object) 80L, get(span, "0", "remoteEndpoint", "port"));
        assertEquals("5.6.7.8", get(span, "0", "localEndpoint", "ipv4"));
    }


    @Test
    public void localIpv4AsInetAddressIsSentAsItsIpv4() throws Exception {
        Object span = sentSpan("local.ipv4",
                InetAddress.getByAddress(new byte[]{5, 6, 7, 8}), TracerLib.OPENTRACING_TAGS);

        assertEquals("5.6.7.8", get(span, "0", "localEndpoint", "ipv4"));
        assertEquals((Object) 8080L, get(span, "0", "localEndpoint", "port"));
        assertEquals("1.2.3.4", get(span, "0", "remoteEndpoint", "ipv4"));
    }


    @Test
    public void unprintableOrNonAddressValueIsSentAsDefaultIpv4() throws Exception {
        // Not value.toString(): the Hostile one throws from it
        for (Object value : new Object[]{new GlueFixtures.Hostile(), 42}) {
            String what = value.getClass().getSimpleName();

            Object remote = sentSpan("network.peer.address", value, TracerLib.OPENTRACING_TAGS);
            assertEquals(what, "127.0.0.1", get(remote, "0", "remoteEndpoint", "ipv4"));
            assertEquals(what, "5.6.7.8", get(remote, "0", "localEndpoint", "ipv4"));

            Object local = sentSpan("local.ipv4", value, TracerLib.OPENTRACING_TAGS);
            assertEquals(what, "127.0.0.1", get(local, "0", "localEndpoint", "ipv4"));
            assertEquals(what, "1.2.3.4", get(local, "0", "remoteEndpoint", "ipv4"));
        }
    }


    @Test
    public void nullAddressIsSentAsDefaultIpv4() throws Exception {
        assertEquals("127.0.0.1",
                get(sentSpan("network.peer.address", null, TracerLib.OPENTRACING_TAGS), "0", "remoteEndpoint", "ipv4"));
        assertEquals("127.0.0.1",
                get(sentSpan("local.ipv4", null, TracerLib.OPENTRACING_TAGS), "0", "localEndpoint", "ipv4"));
    }


    @Test
    public void addressTextWithPortIsSearchedForIpv4() throws Exception {
        Object span = sentSpan("network.peer.address", "/1.2.3.4:80", TracerLib.OPENTRACING_TAGS);

        assertEquals("1.2.3.4", get(span, "0", "remoteEndpoint", "ipv4"));
    }


    @Test
    public void remotePortOutsideIntRangeIsLeftOutAndSpanIsKept() throws Exception {
        Object span = sentSpan("network.peer.port", "9999999999", TracerLib.OPENTRACING_TAGS);

        assertEquals("1.2.3.4", get(span, "0", "remoteEndpoint", "ipv4"));
        assertNull(get(span, "0", "remoteEndpoint", "port"));
        assertEquals((Object) 8080L, get(span, "0", "localEndpoint", "port"));
        assertEquals("9999999999", get(span, "0", "tags", "network.peer.port"));
    }


    @Test
    public void localPortOutsideIntRangeIsLeftOutAndSpanIsKept() throws Exception {
        Object span = sentSpan("local.port", "9999999999", TracerLib.OPENTRACING_TAGS);

        assertEquals("5.6.7.8", get(span, "0", "localEndpoint", "ipv4"));
        assertNull(get(span, "0", "localEndpoint", "port"));
        assertEquals((Object) 80L, get(span, "0", "remoteEndpoint", "port"));
    }


    @Test
    public void portStringInIntRangeIsSentAsNumber() throws Exception {
        assertEquals((Object) 8080L,
                get(sentSpan("network.peer.port", "8080", TracerLib.OPENTRACING_TAGS), "0", "remoteEndpoint", "port"));
        assertEquals((Object) 8080L,
                get(sentSpan("local.port", "8080", TracerLib.OPENTRACING_TAGS), "0", "localEndpoint", "port"));
    }


    private static final int LARGE = 1024 * 1024;


    private TraceRecord withPath(String path) {
        TraceRecord tr = tr1();
        tr.setAttr(sid("url.path"), path);
        return tr;
    }


    private DTraceFormatterZJ formatter() {
        return new DTraceFormatterZJ(config, symbols, TracerLib.OPENTRACING_TAGS);
    }


    /** @return the span of {@link #withPath} as sent alone, without the brackets of its array */
    private String spanText(String path) {
        String s = new String(formatter().format(records(withPath(path)), LARGE, LARGE));
        return s.substring(1, s.length() - 1);
    }


    private static List<TraceRecord> records(TraceRecord... trs) {
        return new LinkedList<TraceRecord>(Arrays.asList(trs));
    }


    @Test
    public void severalSpansAreSentAsOneJsonArray() throws Exception {
        List<TraceRecord> acc = records(withPath("/a.jsp"), withPath("/b.jsp"), withPath("/c.jsp"));

        String sent = new String(formatter().format(acc, LARGE, LARGE));

        assertEquals("[" + spanText("/a.jsp") + "," + spanText("/b.jsp") + "," + spanText("/c.jsp") + "]", sent);
        Object json = new JSONReader().read(sent);
        assertEquals("/a.jsp", get(json, "0", "tags", "url.path"));
        assertEquals("/b.jsp", get(json, "1", "tags", "url.path"));
        assertEquals("/c.jsp", get(json, "2", "tags", "url.path"));
        assertTrue(acc.isEmpty());
    }


    /** Formats until the list is empty. */
    private List<String> formatAll(List<TraceRecord> acc, int hardLimit) {
        DTraceFormatterZJ formatter = formatter();
        List<String> res = new ArrayList<String>();
        while (!acc.isEmpty()) {
            byte[] buf = formatter.format(acc, 64 * 1024, hardLimit);
            if (buf != null) {
                assertTrue("length " + buf.length + " above " + hardLimit, buf.length <= hardLimit);
                res.add(new String(buf));
            }
        }
        return res;
    }


    @Test(timeout = 10000)
    public void spansAboveHardLimitTogetherAreSentOverSuccessiveCalls() {
        String a = spanText("/a.jsp"), b = spanText("/b.jsp"), c = spanText("/c.jsp");
        int n = a.getBytes().length;

        // exactly two spans: two brackets and one comma
        assertEquals(Arrays.asList("[" + a + "," + b + "]", "[" + c + "]"),
                formatAll(records(withPath("/a.jsp"), withPath("/b.jsp"), withPath("/c.jsp")), 2 * n + 3));

        // one byte short of two spans
        assertEquals(Arrays.asList("[" + a + "]", "[" + b + "]", "[" + c + "]"),
                formatAll(records(withPath("/a.jsp"), withPath("/b.jsp"), withPath("/c.jsp")), 2 * n + 2));
    }


    @Test(timeout = 10000)
    public void spanAboveHardLimitAloneIsDroppedWithAWarning() {
        String a = spanText("/a.jsp"), b = spanText("/b.jsp");
        String longPath = "/" + new String(new char[2000]).replace('\0', 'x');
        int size = spanText(longPath).getBytes().length + 2;
        int limit = 2 * a.getBytes().length + 3;

        try (MetricLogCapture log = new MetricLogCapture()) {
            assertEquals(Arrays.asList("[" + a + "," + b + "]"),
                    formatAll(records(withPath(longPath), withPath("/a.jsp"), withPath("/b.jsp")), limit));
            List<String> warnings = log.lines(ZorkaLogLevel.WARN, "");
            assertEquals(warnings.toString(), 1, warnings.size());
            assertTrue(warnings.get(0), warnings.get(0).contains(String.valueOf(size)));
            assertTrue(warnings.get(0), warnings.get(0).contains(String.valueOf(limit)));
        }

        try (MetricLogCapture log = new MetricLogCapture()) {
            assertEquals(Arrays.asList("[" + a + "]", "[" + b + "]"),
                    formatAll(records(withPath("/a.jsp"), withPath(longPath), withPath("/b.jsp")), limit));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "").size());
        }
    }


    @Test(timeout = 10000)
    public void outputDropsOversizedSpanWithAWarningAndReturns() {
        String longPath = "/" + new String(new char[49999]).replace('\0', 'x');

        try (MetricLogCapture log = new MetricLogCapture()) {
            new DTraceOutput(formatter(), rawOutput).submit(withPath(longPath));

            assertEquals(0, results.size());
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "").size());
        }
    }


}
