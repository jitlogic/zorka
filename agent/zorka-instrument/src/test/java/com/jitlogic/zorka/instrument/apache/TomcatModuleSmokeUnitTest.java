package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.Attribute;
import javax.management.AttributeList;
import javax.management.AttributeNotFoundException;
import javax.management.DynamicMBean;
import javax.management.MBeanAttributeInfo;
import javax.management.MBeanInfo;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code tomcat.*} Zabbix Keys over fake Catalina MBeans in the platform MBean server. */
public class TomcatModuleSmokeUnitTest {

    /** MBean with fixed attributes, named in lower camel case as Tomcat's modeler MBeans are. */
    public static class FakeCatalinaMBean implements DynamicMBean {
        private final Map<String, Object> attrs = new HashMap<String, Object>();

        FakeCatalinaMBean(Object... kv) {
            for (int i = 0; i < kv.length; i += 2) {
                attrs.put((String) kv[i], kv[i + 1]);
            }
        }

        @Override
        public Object getAttribute(String attribute) throws AttributeNotFoundException {
            if (!attrs.containsKey(attribute)) {
                throw new AttributeNotFoundException(attribute);
            }
            return attrs.get(attribute);
        }

        @Override
        public void setAttribute(Attribute attribute) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AttributeList getAttributes(String[] attributes) {
            AttributeList ret = new AttributeList();
            for (String a : attributes) {
                if (attrs.containsKey(a)) {
                    ret.add(new Attribute(a, attrs.get(a)));
                }
            }
            return ret;
        }

        @Override
        public AttributeList setAttributes(AttributeList attributes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object invoke(String actionName, Object[] params, String[] signature) {
            throw new UnsupportedOperationException();
        }

        @Override
        public MBeanInfo getMBeanInfo() {
            List<MBeanAttributeInfo> infos = new ArrayList<MBeanAttributeInfo>();
            for (Map.Entry<String, Object> e : attrs.entrySet()) {
                infos.add(new MBeanAttributeInfo(e.getKey(), e.getValue().getClass().getName(), e.getKey(),
                    true, false, false));
            }
            return new MBeanInfo(getClass().getName(), "fake", infos.toArray(new MBeanAttributeInfo[0]),
                null, null, null);
        }
    }

    private static final String SERVLET =
        "Catalina:j2eeType=Servlet,J2EEServer=none,J2EEApplication=none,WebModule=//localhost/app,name=default";

    private final MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();
    private final List<ObjectName> registered = new ArrayList<ObjectName>();
    private InstrumentFixture fixture;

    private void register(String name, Object mbean) throws Exception {
        ObjectName on = new ObjectName(name);
        mbs.registerMBean(mbean, on);
        registered.add(on);
    }

    @Before
    public void setUp() throws Exception {
        register("Catalina:type=ThreadPool,name=http-test", new FakeCatalinaMBean("currentThreadsBusy", 50, "maxThreads", 100));
        register("Catalina:type=ThreadPool,name=http-zero", new FakeCatalinaMBean("currentThreadsBusy", 5, "maxThreads", 0));
        register(SERVLET, new FakeCatalinaMBean("requestCount", 42, "errorCount", 3, "processingTime", 1000L));
        fixture = InstrumentFixture.builder().modules("apache/tomcat").start();
    }

    @After
    public void tearDown() throws Exception {
        if (fixture != null) {
            fixture.close();
        }
        for (ObjectName on : registered) {
            mbs.unregisterMBean(on);
        }
    }

    @Test
    public void createsTheChainAndRegistersKeys() {
        assertTrue(fixture.createdModules().toString(), fixture.createdModules().containsAll(
            java.util.Arrays.asList("jvm", "http", "apache/catalina", "apache/tomcat")));
        for (String k : new String[]{"tomcat.thread_util", "tomcat.servlet.discovery", "tomcat.servlet.requests",
            "tomcat.servlet.errors", "tomcat.servlet.peak", "tomcat.servlet.time", "tomcat.jsp.discovery",
            "tomcat.jsp.count", "tomcat.jsp.reloads"}) {
            ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup(k);
            assertNotNull(k, info);
            assertEquals("apache/tomcat", info.owner());
        }
    }

    @Test
    public void threadUtil() {
        assertEquals(50.0, (Double) fixture.zabbix("tomcat.thread_util[\"http-test\"]"), 0.001);
        assertEquals("numeric zero check (Fix 6)", 0.0,
            (Double) fixture.zabbix("tomcat.thread_util[\"http-zero\"]"), 0.0);
        assertNull(fixture.zabbix("tomcat.thread_util[\"no-such-pool\"]"));
    }

    @Test
    public void servletKeys() {
        String args = "[\"none\",\"none\",\"//localhost/app\",\"default\"]";
        assertEquals(42, ((Number) fixture.zabbix("tomcat.servlet.requests" + args)).intValue());
        assertEquals(3, ((Number) fixture.zabbix("tomcat.servlet.errors" + args)).intValue());
        String json = String.valueOf(fixture.zabbix("tomcat.servlet.discovery[]"));
        assertTrue(json, json.contains("\"{#NAME}\":\"default\""));
    }
}
