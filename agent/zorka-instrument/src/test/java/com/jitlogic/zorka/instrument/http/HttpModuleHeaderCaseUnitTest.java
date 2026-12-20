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

/** {@code http.headers.include} matches header names ignoring case (HTTP/2 sends lower-case names). */
public class HttpModuleHeaderCaseUnitTest {

    private static final String[] SPELLINGS = {"x-test", "X-TEST", "X-Test"};

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
            fixture = null;
        }
    }

    private Map<String, Object> run(String include, String spelling) {
        fixture = InstrumentFixture.builder().tracer(true).modules("http")
            .prop("http.headers", "yes")
            .prop("http.headers.include", include)
            .start();

        FakeServletRequest req = new FakeServletRequest("/x", "GET", null).header("Accept", "text/html")
            .header(spelling, "in");
        FakeServletResponse resp = new FakeServletResponse(200).header("Accept", "text/plain")
            .header(spelling, "out");

        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", resp);
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        return fixture.traceAttrs();
    }

    private static void assertOnlyIncluded(Map<String, Object> attrs) {
        assertEquals(attrs.toString(), "in", attrs.get("http.request.header.x-test"));
        assertEquals(attrs.toString(), "out", attrs.get("http.response.header.x-test"));
        assertFalse(attrs.toString(), attrs.containsKey("http.request.header.accept"));
        assertFalse(attrs.toString(), attrs.containsKey("http.response.header.accept"));
    }

    @Test
    public void includeMatchesAllSpellings() {
        for (String include : SPELLINGS) {
            for (String sent : SPELLINGS) {
                assertOnlyIncluded(run(include, sent));
                tearDown();
            }
        }
    }

    @Test
    public void includeRegexMatchesAllSpellings() {
        for (String sent : SPELLINGS) {
            assertOnlyIncluded(run("~x-t.st", sent));
            tearDown();
        }
    }

    @Test
    public void matchingIsIndependentOfDefaultLocale() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            assertOnlyIncluded(run("X-TEST", "x-test"));
        } finally {
            Locale.setDefault(saved);
        }
    }
}
