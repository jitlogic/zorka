package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** The {@code http.*} Zabbix Keys, with the requests of the bundled templates. */
public class HttpModuleKeysUnitTest {

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        // jvm registers the platform MBean server as "java" (zorka.mbs.autoregister), where the stats live
        fixture = InstrumentFixture.builder().tracer(true).modules("jvm", "http")
            .prop("http.instrument.servlet", "yes")
            .prop("http.tags", "yes")
            .prop("http.tags.1", "API")
            .prop("http.tags.1.uri", "/api/.*")
            .prop("http.tags.1.desc", "API calls")
            .start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    @Test
    public void keysAreRegisteredWithTwoArgumentsAndThereIsNoSla() {
        for (String k : new String[]{"discovery", "calls", "errors", "peak", "threads", "avg1", "avg5", "avg15"}) {
            ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup("http." + k);
            assertNotNull("http." + k + " in " + fixture.agent().getZabbixKeyRegistry().names(), info);
            assertEquals("http", info.owner());
            assertTrue("http." + k + " takes 2 arguments", info.accepts(2));
        }
        assertNull(fixture.agent().getZabbixKeyRegistry().lookup("http.sla"));
    }

    @Test
    public void countsAreNumbersBeforeAndAfterACall() {
        assertEquals(0, ((Number) fixture.zabbix("http.calls[\"stats\",\"ALL\"]")).intValue());
        assertTrue(fixture.zabbix("http.threads[\"stats\",\"ALL\"]") instanceof Number);

        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest("/api/x", "GET", null));
        rec.put("RESP", new FakeServletResponse(200));
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(1, ((Number) fixture.zabbix("http.calls[\"stats\",\"ALL\"]")).intValue());
        assertEquals(0, ((Number) fixture.zabbix("http.errors[\"stats\",\"ALL\"]")).intValue());
        assertTrue(fixture.zabbix("http.peak[\"stats\",\"ALL\"]") instanceof Number);
        assertTrue(fixture.zabbix("http.threads[\"stats\",\"ALL\"]") instanceof Number);
        assertEquals(1, ((Number) fixture.zabbix("http.calls[\"byTag\",\"API\"]")).intValue());
    }

    @Test
    public void discoveryListsTags() {
        String json = String.valueOf(fixture.zabbix("http.discovery[\"byTag\",\"TAG\"]"));
        assertTrue(json, json.contains("\"data\""));
        assertTrue(json, json.contains("API"));
        assertTrue(json, json.contains("API calls"));
    }
}
