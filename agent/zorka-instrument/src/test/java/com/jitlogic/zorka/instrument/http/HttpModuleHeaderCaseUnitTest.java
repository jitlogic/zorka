package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code http.headers.include} / {@code .exclude} match header names ignoring case (HTTP/2 sends lower-case names). */
public class HttpModuleHeaderCaseUnitTest {

    private static final String[] SPELLINGS = {"authorization", "AUTHORIZATION", "Authorization"};

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
            fixture = null;
        }
    }

    private Map<String, Object> run(String key, String value) {
        fixture = InstrumentFixture.builder().tracer(true).modules("http")
            .prop("http.instrument.servlet", "yes")
            .prop(key, value)
            .start();

        FakeServletRequest req = new FakeServletRequest("/x", "GET", null).header("Accept", "text/html");
        FakeServletResponse resp = new FakeServletResponse(200).header("Accept", "text/plain");
        for (String s : SPELLINGS) {
            req.header(s, "secret-in");
            resp.header(s, "secret-out");
        }

        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", resp);
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        return fixture.traceAttrs();
    }

    private static void assertExcluded(Map<String, Object> attrs) {
        for (String s : SPELLINGS) {
            assertFalse(s + " in: " + attrs, attrs.containsKey("http.request.header." + s.toLowerCase(Locale.ROOT)));
            assertFalse(s + " out: " + attrs, attrs.containsKey("http.response.header." + s.toLowerCase(Locale.ROOT)));
        }
        assertEquals(attrs.toString(), "text/html", attrs.get("http.request.header.accept"));
        assertEquals(attrs.toString(), "text/plain", attrs.get("http.response.header.accept"));
    }

    private static void assertOnlyIncluded(Map<String, Object> attrs) {
        assertEquals(attrs.toString(), "secret-in", attrs.get("http.request.header.authorization"));
        assertEquals(attrs.toString(), "secret-out", attrs.get("http.response.header.authorization"));
        assertFalse(attrs.toString(), attrs.containsKey("http.request.header.accept"));
        assertFalse(attrs.toString(), attrs.containsKey("http.response.header.accept"));
    }

    @Test
    public void excludeMatchesAllSpellings() {
        assertExcluded(run("http.headers.exclude", "Authorization"));
    }

    @Test
    public void includeMatchesAllSpellings() {
        assertOnlyIncluded(run("http.headers.include", "Authorization"));
    }

    @Test
    public void excludeRegexMatchesAllSpellings() {
        assertExcluded(run("http.headers.exclude", "~Authori.ation"));
    }

    @Test
    public void matchingIsIndependentOfDefaultLocale() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            assertExcluded(run("http.headers.exclude", "Authorization"));
            tearDown();
            assertOnlyIncluded(run("http.headers.include", "Authorization"));
        } finally {
            Locale.setDefault(saved);
        }
    }
}
