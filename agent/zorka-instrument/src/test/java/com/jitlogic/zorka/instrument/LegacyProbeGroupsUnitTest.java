/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.mod.MetricDeclaration;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The Probes of the existing EJB, app-server, CXF and Axis2 Modules belong to the Probe Groups {@code ejb},
 * {@code http.server}, {@code soap} and {@code jaxrs}: a group set to {@code no} registers none of its Probes and
 * exports none of its metrics, and the retired on/off keys are obsolete.
 */
public class LegacyProbeGroupsUnitTest {

    private static final String[] MODULES = {"servers/jbossejb", "servers/wls", "servers/glassfish",
        "servers/grizzly", "apache/cxf", "apache/axis2"};

    /** The Probes of the Modules above and their groups. */
    private static final Map<String, String> GROUPS = new LinkedHashMap<String, String>();

    static {
        GROUPS.put("JBOSS_EJB", "ejb");
        GROUPS.put("JBOSS_EJB3", "ejb");
        GROUPS.put("WLS_EJB", "ejb");
        GROUPS.put("GLASSFISH_EJB", "ejb");
        GROUPS.put("WLS_HTTP", "http.server");
        GROUPS.put("GRIZZLY_HTTP", "http.server");
        GROUPS.put("CXF_SOAP_SERVICE", "soap");
        GROUPS.put("CXF_REST_SERVICE", "jaxrs");
        GROUPS.put("CXF_WS_CLIENT", "soap");
        GROUPS.put("AXIS2_SERVER_INVOKE", "soap");
    }

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture startWith(String[] modules, String... props) {
        if (fixture != null) {
            fixture.close();
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules(modules);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private InstrumentFixture start(String... props) {
        return startWith(MODULES, props);
    }

    private static Set<String> probes(InstrumentFixture f) {
        return new TreeSet<String>(f.sdefs().keySet());
    }

    /** @return the Probes of GROUPS that belong to the group */
    private static Set<String> probesOf(String group) {
        Set<String> ret = new TreeSet<String>();
        for (Map.Entry<String, String> e : GROUPS.entrySet()) {
            if (e.getValue().equals(group)) {
                ret.add(e.getKey());
            }
        }
        return ret;
    }

    /** @return the {@code metric ...} lines of the snapshot that are declared through the group */
    private List<String> metricLines(String group) {
        List<String> ret = new ArrayList<String>();
        for (ModuleSlot slot : fixture.slots()) {
            for (MetricDeclaration d : slot.metrics()) {
                if (group.equals(d.group())) {
                    ret.add(d.definition().otelName());
                }
            }
        }
        return ret;
    }

    /** The group is off: none of its Probes, all other Probes of GROUPS, no metric of the group. */
    private void assertGroupOff(String group) {
        Set<String> expected = new TreeSet<String>(GROUPS.keySet());
        expected.removeAll(probesOf(group));
        Set<String> actual = probes(fixture);
        actual.retainAll(GROUPS.keySet());
        assertEquals(group + " off", expected, actual);
        assertEquals(group + " off: " + metricLines(group), new ArrayList<String>(), metricLines(group));
    }

    @Test
    public void everyProbeBelongsToItsGroup() {
        start();

        for (Map.Entry<String, String> e : GROUPS.entrySet()) {
            SpyDefinition sdef = (SpyDefinition) fixture.sdefs().get(e.getKey());
            assertNotNull(e.getKey() + " is not registered", sdef);
            assertEquals(e.getKey(), e.getValue(), sdef.getGroup());
        }
    }

    @Test
    public void ejbOffRegistersNoEjbProbeAndNoRpcMetric() {
        start("ejb.instrument", "no");

        assertGroupOff("ejb");
        assertNull(fixture.agent().getMetricStore().find("rpc.server.duration"));
    }

    @Test
    public void obsoleteEjbSwitchWarnsOnceAndChangesNothing() {
        Set<String> without = probes(start());
        try (LogCapture log = LogCapture.start()) {
            start("ejb", "no");

            assertEquals(without, probes(fixture));
            assertOneWarning(log, "ejb", "ejb.instrument");
        }
    }

    @Test
    public void httpServerOffRegistersNeitherWlsNorGrizzlyHttpAndDeclaresNoMetricOfTheGroup() {
        start("http.server.instrument", "no");

        assertGroupOff("http.server");
        assertFalse(probes(fixture).contains("WLS_HTTP") || probes(fixture).contains("GRIZZLY_HTTP"));
    }

    @Test
    public void obsoleteWlsAndGrizzlyHttpSwitchesWarnOnceEachAndChangeNothing() {
        Set<String> without = probes(start());
        for (String key : new String[]{"http.instrument.wls", "http.instrument.grizzly"}) {
            try (LogCapture log = LogCapture.start()) {
                start(key, "no");

                assertEquals(key, without, probes(fixture));
                assertOneWarning(log, key, "http.server.instrument");
            }
        }
    }

    @Test
    public void soapOffRegistersNoSoapProbeAndNoSoapMetricButKeepsTheRest() {
        start("soap.instrument", "no");

        assertGroupOff("soap");
        assertNull(fixture.agent().getMetricStore().find("soap.server.request.duration"));
        assertNotNull(fixture.agent().getMetricStore().find("jaxrs.server.request.duration"));
    }

    @Test
    public void jaxrsOffRegistersNoRestProbeAndNoCxfRestMetric() {
        start("jaxrs.instrument", "no");

        assertGroupOff("jaxrs");
        assertNotNull(fixture.agent().getMetricStore().find("soap.server.request.duration"));
    }

    @Test
    public void jaxrsOffExportsNoJaxrsMetricWhenCxfIsTheOnlyDeclarer() {
        startWith(new String[]{"apache/cxf"}, "jaxrs.instrument", "no");

        assertFalse(fixture.sdefs().containsKey("CXF_REST_SERVICE"));
        assertTrue(fixture.sdefs().containsKey("CXF_SOAP_SERVICE"));
        assertNull(fixture.agent().getMetricStore().find("jaxrs.server.request.duration"));
    }

    @Test
    public void axis2ProbeIsInTheSoapGroupWithItsMetric() {
        startWith(new String[]{"apache/axis2"});

        assertEquals("soap", ((SpyDefinition) fixture.sdefs().get("AXIS2_SERVER_INVOKE")).getGroup());
        assertEquals(Arrays.asList("soap.server.request.duration"), metricLines("soap"));
    }

    @Test
    public void soapOffRegistersNoAxis2ProbeAndNoSoapMetric() {
        startWith(new String[]{"apache/axis2"}, "soap.instrument", "no");

        assertFalse(fixture.sdefs().containsKey("AXIS2_SERVER_INVOKE"));
        assertEquals(new ArrayList<String>(), metricLines("soap"));
        assertNull(fixture.agent().getMetricStore().find("soap.server.request.duration"));
    }

    /** Exactly one WARN line names the retired key as obsolete, and it names the replacement key. */
    private static void assertOneWarning(LogCapture log, String key, String replacement) {
        List<String> w = new ArrayList<String>();
        for (String l : log.lines(ZorkaLogLevel.WARN)) {
            if (l.contains("'" + key + "'")) {
                w.add(l);
            }
        }
        assertEquals(w.toString(), 1, w.size());
        assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
        assertTrue(w.get(0), w.get(0).contains(replacement));
    }
}
