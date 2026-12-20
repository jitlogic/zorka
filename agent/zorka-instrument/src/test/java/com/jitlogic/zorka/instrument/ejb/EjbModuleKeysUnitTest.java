package com.jitlogic.zorka.instrument.ejb;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.ejb.fake.FakeInvocation;
import com.jitlogic.zorka.instrument.ejb.fake.FakeInvokeWrapper;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The EJB Probes of every container Module (JBoss EJB and EJB3, WebLogic, GlassFish): Trace Type {@code rpc},
 * attribute names, and the metric {@code rpc.server.duration} with its Zabbix family {@code rpc.server}.
 */
public class EjbModuleKeysUnitTest {

    private static final String CLASS = "java.lang.String";
    private static final String METHOD = "length";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** A container: the Module that defines it, its Probe and the record fields its Probe fetches on enter. */
    private enum Container {
        JBOSS_EJB("servers/jbossejb"), JBOSS_EJB3("servers/jbossejb"), WLS_EJB("servers/wls"),
        GLASSFISH_EJB("servers/glassfish");

        final String module;

        Container(String module) {
            this.module = module;
        }

        Map<String, Object> rec(Method m, Object... args) {
            Map<String, Object> rec = new HashMap<String, Object>();
            switch (this) {
                case JBOSS_EJB:
                    rec.put("INV", new FakeInvocation(m, args));
                    break;
                case WLS_EJB:
                    rec.put("IWRAP", new FakeInvokeWrapper(m));
                    rec.put("ARGS", args);
                    break;
                default:
                    rec.put("MDESC", m);
                    rec.put("ARGS", args);
            }
            rec.put("T", 2000000L);
            return rec;
        }
    }

    private InstrumentFixture start(Container c, String... props) {
        if (fixture != null) {
            fixture.close();
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("jvm", c.module);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private void call(Container c, Object... args) throws Exception {
        Map<String, Object> rec = c.rec(String.class.getMethod(METHOD), args);
        rec.put("RET", 5);
        fixture.run(c.name(), rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void everyContainerBeginsAnRpcSpanOfTheEjb() throws Exception {
        for (Container c : Container.values()) {
            start(c);
            call(c, "arg0");

            Map<String, Object> a = fixture.traceAttrs();
            assertEquals(c.name(), TraceTypes.RPC, fixture.traceType());
            assertEquals(c + " " + a, "ejb", a.get("rpc.system"));
            assertEquals(c.name(), CLASS, a.get("rpc.service"));
            assertEquals(c.name(), METHOD, a.get("rpc.method"));
            assertEquals(c.name(), "arg0", a.get("zorka.call.arg.0"));
            assertEquals(c.name(), "5", a.get("zorka.call.result"));
            assertTrue(c.name(), a.containsKey("process.pid"));
            for (String k : a.keySet()) {
                assertFalse(c + " " + k, k.startsWith("ejb.") || k.startsWith("local."));
            }
        }
    }

    @Test
    public void ejbParamsOffLeavesOnlyIdentifyingAttributes() throws Exception {
        start(Container.GLASSFISH_EJB, "ejb.params", "no");
        call(Container.GLASSFISH_EJB, "arg0");

        assertFalse(fixture.traceAttrs().toString(), fixture.traceAttrs().containsKey("zorka.call.arg.0"));
        assertEquals(CLASS, fixture.traceAttrs().get("rpc.service"));
    }

    @Test
    public void everyContainerCountsOneCallInTheRpcServerFamily() throws Exception {
        for (Container c : Container.values()) {
            start(c);
            call(c);

            String series = "[ejb," + CLASS + "," + METHOD + "]";
            assertEquals(c.name(), 1L, fixture.zabbix("rpc.server.calls" + series));
            assertEquals(c.name(), 0L, fixture.zabbix("rpc.server.errors" + series));
            assertEquals(c.name(), 1L, fixture.zabbix("rpc.server.calls[]"));
            assertEquals(c.name(), 2L, fixture.zabbix("rpc.server.time" + series));
            String discovery = String.valueOf(fixture.zabbix("rpc.server.discovery"));
            assertTrue(c + " " + discovery, discovery.contains(CLASS) && discovery.contains(METHOD)
                && discovery.contains("ejb"));
        }
    }

    @Test
    public void aFailedCallCountsAnError() throws Exception {
        for (Container c : Container.values()) {
            start(c);
            Map<String, Object> rec = c.rec(String.class.getMethod(METHOD));
            rec.put("ERR", new IllegalStateException("boom"));

            fixture.run(c.name(), rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

            assertEquals(c.name(), 1L, fixture.zabbix("rpc.server.calls[ejb," + CLASS + "," + METHOD + "]"));
            assertEquals(c.name(), 1L, fixture.zabbix("rpc.server.errors[ejb," + CLASS + "," + METHOD + "]"));
        }
    }

    @Test
    public void ejbTagsCountCallsInTheTagFamily() throws Exception {
        for (Container c : Container.values()) {
            start(c, "ejb.tags", "yes", "ejb.tags.1", "STRINGS", "ejb.tags.1.class", "java\\.lang\\.String");
            call(c);

            assertEquals(c.name(), 1L, fixture.zabbix("zorka.tag.calls[ejb,STRINGS]"));
            assertEquals(c.name(), 0L, fixture.zabbix("zorka.tag.calls[ejb,OTHER]"));
        }
    }

    @Test
    public void noEjbKeysAreLeft() {
        start(Container.JBOSS_EJB3);
        for (String name : fixture.agent().getZabbixKeyRegistry().names()) {
            assertFalse(name, name.startsWith("ejb."));
        }
        assertNotNull(fixture.agent().getZabbixKeyRegistry().lookup("rpc.server.calls"));
    }

    @Test
    public void obsoleteStatsMBeanKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            start(Container.JBOSS_EJB3, "ejb.stats.mbean", "zorka:type=ZorkaStats,name=Mine");

            List<String> w = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("ejb.stats.mbean")) {
                    w.add(l);
                }
            }
            assertEquals(w.toString(), 1, w.size());
            assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
        }
    }
}
