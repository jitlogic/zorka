package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.slf4j.impl.ZorkaLogLevel;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The {@code http.server} Zabbix family of {@code http.server.request.duration} (calls, errors, in-flight peak,
 * discovery), the {@code zorka.tag} family of the {@code http.tags} classifiers, and the obsolete keys, through the
 * agent's Zabbix dispatcher. The old {@code http.*} keys are gone.
 */
public class HttpModuleKeysUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
    }

    @After
    public void tearDown() throws Exception {
        if (fixture != null) {
            fixture.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private InstrumentFixture start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("http");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static Map<String, Object> rec(String uri, String method, int status) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest(uri, method, null));
        rec.put("RESP", new FakeServletResponse(status));
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        return rec;
    }

    private Map<String, Object> call(String uri, String method, int status) {
        return fixture.run("SERVLET_HTTP", rec(uri, method, status), SpyLib.ON_ENTER, SpyLib.ON_RETURN,
            SpyLib.ON_SUBMIT);
    }

    @Test
    public void callsAreCountedBySeriesAndInTotal() {
        start();
        assertEquals(0L, fixture.zabbix("http.server.calls[]"));

        call("/a", "GET", 404);
        call("/b", "GET", 200);

        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),404]"));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),200]"));
        assertEquals(2L, fixture.zabbix("http.server.calls[GET]"));
        assertEquals(2L, fixture.zabbix("http.server.calls[]"));
        assertEquals(0L, fixture.zabbix("http.server.errors[GET,(unmatched),404]"));
    }

    @Test
    public void statusInErrorCodesIsAnErrorOfThatSeriesWithTheStatusAsErrorType() {
        start("http.error.codes", "404");
        Map<String, Object> failed = call("/a", "GET", 404);
        Map<String, Object> ok = call("/a", "GET", 200);

        assertEquals("404", failed.get(Spy.ERROR_TYPE));
        assertNull(ok.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("http.server.errors[GET,(unmatched),404]"));
        assertEquals(1L, fixture.zabbix("http.server.errors[]"));
        assertEquals(0L, fixture.zabbix("http.server.errors[GET,(unmatched),200]"));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),404]"));
    }

    @Test
    public void exceptionIsAnErrorWithTheClassNameAsErrorType() {
        start();
        Map<String, Object> rec = rec("/a", "GET", 500);
        rec.put("EX", new IllegalStateException("boom"));
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals("java.lang.IllegalStateException", rec.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("http.server.errors[GET,(unmatched),500]"));
        assertEquals("boom", fixture.traceAttrs().get("exception.message"));
        assertEquals("java.lang.IllegalStateException", fixture.traceAttrs().get("error.type"));
    }

    @Test
    public void activeRequestsCountRequestsInProgress() {
        start();
        List<Map<String, Object>> recs = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 2; i++) {
            Map<String, Object> r = rec("/a", "GET", 200);
            recs.add(r);
            fixture.run("SERVLET_HTTP", r, SpyLib.ON_ENTER);
        }
        taskScheduler.runCycle("*");
        assertEquals(2.0, (Double) fixture.zabbix("http.server.active_requests.value"), 0.0);

        for (Map<String, Object> r : recs) {
            fixture.run("SERVLET_HTTP", r, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        }
        taskScheduler.runCycle("*");
        assertEquals(0.0, (Double) fixture.zabbix("http.server.active_requests.value"), 0.0);
        assertEquals(2L, fixture.zabbix("http.server.calls[]"));
    }

    @Test
    public void discoveryListsTheSeries() {
        start();
        call("/a", "GET", 404);
        call("/a", "POST", 200);

        String json = String.valueOf(fixture.zabbix("http.server.discovery"));
        assertTrue(json, json.contains("{#METHOD}"));
        assertTrue(json, json.contains("{#ROUTE}"));
        assertTrue(json, json.contains("{#STATUS_CODE}"));
        assertTrue(json, json.contains("\"(unmatched)\""));
        assertTrue(json, json.contains("\"GET\""));
        assertTrue(json, json.contains("\"404\""));
        assertTrue(json, json.contains("\"POST\""));
    }

    @Test
    public void statsOffDeclaresNoMetric() {
        start("http.stats", "no");
        call("/a", "GET", 200);

        assertNull(fixture.agent().getMetricStore().find("http.server.request.duration"));
        assertNull(fixture.agent().getMetricStore().find("http.server.active_requests"));
        assertNull(fixture.agent().getMetricStore().find("http.client.request.duration"));
    }

    @Test
    public void tagsCountIntoTheZorkaTagFamily() {
        start("http.tags", "yes", "http.tags.1", "API", "http.tags.1.uri", "/api/.*",
            "http.tags.2", "ADMIN", "http.tags.2.uri", "/admin/.*");
        call("/api/x", "GET", 200);
        call("/api/y", "GET", 200);
        call("/admin/z", "GET", 200);
        call("/other", "GET", 200);

        assertEquals(2L, fixture.zabbix("zorka.tag.calls[http,API]"));
        assertEquals(1L, fixture.zabbix("zorka.tag.calls[http,ADMIN]"));
        assertEquals(1L, fixture.zabbix("zorka.tag.calls[http,OTHER]"));
        assertEquals(4L, fixture.zabbix("http.server.calls[]"));
    }

    @Test
    public void noTagMetricWithoutHttpTags() {
        start();
        assertNull(fixture.agent().getMetricStore().find("zorka.tag.duration"));
    }

    @Test
    public void oldKeysAreGone() {
        start();
        ZabbixKeyRegistry keys = fixture.agent().getZabbixKeyRegistry();
        for (String k : new String[]{"discovery", "calls", "errors", "peak", "threads", "avg1", "avg5", "avg15"}) {
            assertNull("http." + k, keys.lookup("http." + k));
        }
    }

    @Test
    public void obsoleteKeysWarnOncePerKey() {
        try (LogCapture log = LogCapture.start()) {
            start("http.stats.mbean", "zorka:type=ZorkaStats,name=X", "http.tags", "yes",
                "http.instrument.servlet", "yes", "http.stats.congestion", "no", "http.headers.exclude", "x",
                "http.tags.1", "API", "http.tags.1.uri", "/api/.*", "http.tags.1.desc", "API calls",
                "http.tags.0.desc", "Others");

            List<String> warns = log.lines(ZorkaLogLevel.WARN);
            assertEquals(warns.toString(), 1, count(warns, "'http.stats.mbean'"));
            assertEquals(warns.toString(), 1, count(warns, "'http.instrument.servlet'", "http.server.instrument"));
            assertEquals(warns.toString(), 1, count(warns, "'http.stats.congestion'", "http.server.active_requests"));
            assertEquals(warns.toString(), 1, count(warns, "'http.headers.exclude'", "http.headers.include"));
            assertEquals(warns.toString(), 1, count(warns, "'http.tags.1.desc'"));
            assertEquals(warns.toString(), 1, count(warns, "'http.tags.0.desc'"));
        }
    }

    private static int count(List<String> lines, String needle) {
        return count(lines, needle, "obsolete");
    }

    private static int count(List<String> lines, String needle, String hint) {
        int n = 0;
        for (String l : lines) {
            if (l.contains(needle) && l.contains("obsolete") && l.contains(hint)) {
                n++;
            }
        }
        return n;
    }
}
