package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.junit.Assert.*;

/** Defaults and accessors of {@link HttpModule}; no {@code defCfg}: defaults come from the {@code TracerModule}. */
public class HttpModuleConfigUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private HttpModule start(boolean tracer, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(tracer).modules("http");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        HttpModule m = fixture.module(HttpModule.class);
        assertNotNull("created: " + fixture.createdModules(), m);
        return m;
    }

    @Test
    public void traceTimeDefaultsToTracerMinTraceTime() {
        HttpModule m = start(true, "tracer.min.trace.time", "777");
        assertEquals(777L, m.traceTime());
        assertFalse(fixture.agent().getConfig().hasCfg("http.trace.time"));
    }

    @Test
    public void explicitTraceTimeWins() {
        assertEquals(5L, start(true, "tracer.min.trace.time", "777", "http.trace.time", "5").traceTime());
    }

    @Test
    public void traceFollowsTracerAndCaptureIsOffByDefault() {
        HttpModule on = start(true);
        assertTrue(on.trace());
        assertFalse(on.params());
        assertFalse(on.cookies());
        assertFalse(on.headers());
        fixture.close();

        HttpModule off = start(false);
        assertFalse(off.trace());
        assertFalse(off.params());
        assertFalse(off.cookies());
        assertFalse(off.headers());
    }

    @Test
    public void headerCaptureNeedsAnIncludeListBeyondTheNeverList() {
        assertFalse(start(true, "http.headers", "yes").headers());
        fixture.close();
        assertFalse(start(true, "http.headers", "yes", "http.headers.include", "Authorization,cookie").headers());
        fixture.close();
        assertTrue(start(true, "http.headers", "yes", "http.headers.include", "Authorization,x-test").headers());
        fixture.close();
        assertFalse(start(true, "http.headers.include", "x-test").headers());
    }

    @Test
    public void captureFlagsAreIndependentOfHttpTrace() {
        HttpModule m = start(false, "http.trace", "yes", "http.params", "yes");
        assertTrue(m.trace());
        assertTrue(m.params());
        assertFalse(m.cookies());
    }

    @Test
    public void statsDefaults() {
        HttpModule m = start(false);
        assertTrue(m.stats());
        assertNotNull(m.uriQualifier());
        assertNotNull(m.serverEnter());
        assertNotNull(m.serverStats());
        fixture.close();

        m = start(false, "http.stats", "no");
        assertNull(m.serverEnter());
        assertNull(m.serverStats());
    }

    @Test
    public void groupsAreHttpServerAndHttpClient() {
        HttpModule m = start(false);
        assertEquals("http.server", m.serverGroup().name());
        assertEquals("http.client", m.clientGroup().name());
        assertFalse(m.serverGroup().optional());
    }

    @Test
    public void errorCodesComeFromConfig() {
        assertTrue(start(false).errorCodes().isEmpty());
        fixture.close();
        assertEquals(new HashSet<String>(Arrays.asList("500", "503")),
            start(false, "http.error.codes", "500, 503").errorCodes());
    }

    @Test
    public void redirQualifierAndTagsChainOnlyWhenConfigured() {
        HttpModule m = start(true);
        assertNull(m.redirQualifier());
        assertNull(m.tagsChain());
        fixture.close();

        m = start(true, "http.redir.errors", "~.*/error.*", "http.tags", "yes",
            "http.tags.1", "API", "http.tags.1.uri", "/api/.*");
        assertNotNull(m.redirQualifier());
        assertNotNull(m.tagsChain());
    }

    @Test
    public void servletDefinitionIsOnByDefaultAndFollowsTheServerGroup() {
        start(true);
        assertNotNull(fixture.sdefs().get("SERVLET_HTTP"));
        fixture.close();

        start(true, "http.server.instrument", "no");
        assertNull(fixture.sdefs().get("SERVLET_HTTP"));
    }
}
