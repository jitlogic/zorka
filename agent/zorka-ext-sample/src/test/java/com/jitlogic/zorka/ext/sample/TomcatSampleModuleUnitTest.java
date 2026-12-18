package com.jitlogic.zorka.ext.sample;

import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.ext.testkit.ExtensionTestKit;
import com.jitlogic.zorka.ext.testkit.ExtensionTestKit.Stage;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** The sample Extension's {@code sample/tomcat} Module, run through the test kit (no instrumentation). */
public class TomcatSampleModuleUnitTest {

    private static final String HOST_VALVE = "org.apache.catalina.core.StandardHostValve";

    private ExtensionTestKit kit;

    @After
    public void tearDown() {
        if (kit != null) {
            kit.close();
        }
    }

    private ExtensionTestKit started(String... config) {
        kit = ExtensionTestKit.forCatalog("sample", new SampleCatalog());
        for (int i = 0; i + 1 < config.length; i += 2) {
            kit.config(config[i], config[i + 1]);
        }
        return kit.start();
    }

    private static Map<String, Object> rec(Object req) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        return rec;
    }

    @Test
    public void classesPassThePolicyCheck() {
        ExtensionTestKit.assertPolicy(new File("target/classes"));
    }

    @Test
    public void tomcatClassTriggersTheModule() {
        started();
        assertEquals(Collections.singletonList("sample/tomcat"), kit.trigger(HOST_VALVE));
        assertEquals(Collections.singletonList("SAMPLE_TOMCAT"), kit.spyDefinitions());
    }

    @Test
    public void definitionMatchesTheHostValveInvokeOnly() {
        started();
        kit.module("sample/tomcat");
        assertTrue(kit.matches("SAMPLE_TOMCAT", HOST_VALVE, "invoke"));
        assertFalse(kit.matches("SAMPLE_TOMCAT", HOST_VALVE, "event"));
        assertFalse(kit.matches("SAMPLE_TOMCAT", "org.apache.catalina.core.StandardEngineValve", "invoke"));
    }

    @Test
    public void requestIsRecordedAsTraceAttributeAndCounted() {
        started();
        kit.module("sample/tomcat");

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(new FakeRequest("GET", "/hello")));

        assertEquals(Collections.singletonMap("sample.request", (Object) "GET /hello"), kit.traceAttrs());
        assertEquals("1", kit.zabbix("sample.requests[]"));

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(new FakeRequest("POST", "/orders")));
        assertEquals("POST /orders", kit.traceAttrs().get("sample.request"));
        assertEquals("2", kit.zabbix("sample.requests[]"));
    }

    @Test
    public void missingRequestLeavesTheRecordUnchanged() {
        started();
        kit.module("sample/tomcat");

        Map<String, Object> rec = rec(null);
        assertSame(rec, kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec));

        assertEquals(Collections.singletonMap("REQ", null), rec);
        assertTrue(kit.traceAttrs().isEmpty());
        assertEquals("0", kit.zabbix("sample.requests[]"));
        assertEquals(0, kit.extension().errors());
    }

    @Test
    public void failingRequestTripsTheExtensionAtTheErrorLimit() {
        started("ext.error.limit", "2");
        kit.module("sample/tomcat");

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(FakeRequest.failing()));
        assertEquals(ExtensionStatus.LOADED, kit.extension().status());
        assertEquals("a failed request is not counted", "0", kit.zabbix("sample.requests[]"));

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(FakeRequest.failing()));

        assertEquals(ExtensionStatus.TRIPPED, kit.extension().status());
        assertEquals("ZBX_NOTSUPPORTED", kit.zabbix("sample.requests[]"));
        assertTrue(kit.logLines().toString(), kit.logLines().contains("INFO sample/tomcat: stopped after 0 requests"));
    }
}
