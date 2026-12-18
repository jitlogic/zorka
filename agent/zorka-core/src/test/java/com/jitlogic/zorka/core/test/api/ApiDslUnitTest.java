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

package com.jitlogic.zorka.core.test.api;

import com.jitlogic.zorka.api.Jmx;
import com.jitlogic.zorka.api.JmxQuery;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.test.support.TestJmx;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.plugins.ZorkaStatsCollector;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The DSL interfaces of the Extension API, used the way a Module uses them: through API-typed references to the
 * agent's own libraries.
 */
public class ApiDslUnitTest extends ZorkaFixture {

    private Spy apiSpy() {
        return spy;
    }

    private Tracer apiTracer() {
        return tracer;
    }

    @Test
    public void testInstrumentationDefinitionBuiltFromApiTypes() {
        Spy sp = apiSpy();

        SpyDefinition sdef = sp.instrument("API_TEST")
                .onEnter(sp.fetchArg("A", 1), (SpyProcessor) rec -> rec)
                .onReturn(sp.fetchRetVal("R"))
                .include(sp.byMethod("com.example.Handler", "handle"));
        sp.add(sdef);

        assertEquals("API_TEST", sdef.getName());
        assertSame(sdef, spyTransformer.getSdef("API_TEST"));
    }

    @Test
    public void testConfiguringMethodsReturnNewDefinitions() {
        Spy sp = apiSpy();
        SpyDefinition base = sp.instrument("BASE");

        SpyDefinition derived = base.onEnter(sp.fetchArg("A", 1));

        assertNotSame(base, derived);
        assertEquals("BASE", derived.getName());
    }

    @Test
    public void testSubchainRunsLambdaPutAndTracerProcessorsInOrder() {
        Spy sp = apiSpy();
        Tracer tr = apiTracer();

        SpyProcessor chain = sp.subchain(
                sp.put("A", "x"),
                rec -> {
                    rec.put("B", rec.get("A") + "y");
                    return rec;
                },
                tr.flags(Tracer.SUBMIT_TRACE));

        Map<String, Object> rec = new HashMap<String, Object>();
        Map<String, Object> out = chain.process(rec);

        assertNotNull("chain should pass the record", out);
        assertEquals("x", out.get("A"));
        assertEquals("xy", out.get("B"));
    }

    @Test
    public void testSubchainSkipsRestAfterNullAndPassesTheRecord() {
        Spy sp = apiSpy();

        SpyProcessor chain = sp.subchain(sp.put("A", "x"), rec -> null, sp.put("B", "y"));

        Map<String, Object> out = chain.process(new HashMap<String, Object>());

        assertNotNull("subchain does not drop the record", out);
        assertEquals("x", out.get("A"));
        assertFalse("processors after the null one are skipped", out.containsKey("B"));
    }

    @Test
    public void testSpyConstantsEqualCoreConstants() throws Exception {
        assertConstantsEqual(Spy.class, SpyLib.class);
        assertEquals(ZorkaStatsCollector.ACTION_STATS, Spy.ACTION_STATS);
        assertEquals(ZorkaStatsCollector.ACTION_ENTER, Spy.ACTION_ENTER);
        assertEquals(ZorkaStatsCollector.ACTION_EXIT, Spy.ACTION_EXIT);
    }

    @Test
    public void testTracerConstantsEqualCoreConstants() throws Exception {
        assertConstantsEqual(Tracer.class, TracerLib.class);
    }

    @Test
    public void testContextHeadersAreUnmodifiable() {
        try {
            Tracer.CTX_HEADERS.add("x");
            fail("CTX_HEADERS should be unmodifiable");
        } catch (UnsupportedOperationException e) {
            // expected
        }
    }

    // Jmx

    private Jmx apiJmx() {
        return agentInstance.getJmxLib();
    }

    @Test
    public void testJmxGetReadsAttributeAndPath() throws Exception {
        TestJmx bean = makeTestJmx("test:name=bean1,type=TestJmx", 10, 5);
        bean.put("k", "v");

        assertEquals(10L, apiJmx().get("test", "test:name=bean1,type=TestJmx", "Nom"));
        assertEquals("v", apiJmx().get("test", "test:name=bean1,type=TestJmx", "StrMap", "k"));
    }

    @Test
    public void testJmxRateOfNominatorAndDivisor() throws Exception {
        TestJmx bean = makeTestJmx("test:name=bean1,type=TestJmx", 0, 0);
        Jmx jmx = apiJmx();

        assertEquals(0.0, jmx.rate("test", "test:name=bean1,type=TestJmx", "Nom", "Div", 60), 0.01);
        bean.setNom(5);
        bean.setDiv(5);
        assertEquals(1.0, jmx.rate("test", "test:name=bean1,type=TestJmx", "Nom", "Div", 60), 0.01);
    }

    @Test
    public void testJmxDiscoveryFromQueries() throws Exception {
        TestJmx bean1 = makeTestJmx("test:name=bean1,type=TestJmx", 1, 1);
        makeTestJmx("test:name=bean2,type=TestJmx", 2, 2);
        bean1.put("k", "v");
        Jmx jmx = apiJmx();

        JmxQuery query = jmx.query("test", "test:type=TestJmx,*", "name", "type").get("StrMap").listAs("*", "Attr");
        String json = jmx.discovery(query);

        assertTrue(json, json.contains("{#NAME}"));
        assertTrue(json, json.contains("bean1"));
        assertTrue(json, json.contains("{#ATTR}"));
        assertTrue(json, json.contains("\"k\""));
    }

    @Test
    public void testJmxDiscoveryFromFilter() throws Exception {
        makeTestJmx("test:name=bean1,type=TestJmx", 1, 1);

        String json = apiJmx().discovery("test", "test:type=TestJmx,*", "name", "type");

        assertTrue(json, json.contains("{#NAME}"));
        assertTrue(json, json.contains("bean1"));
    }

    @Test
    public void testJmxQueryListAsAndGetValueAs() throws Exception {
        TestJmx bean = makeTestJmx("test:name=bean1,type=TestJmx", 1, 1);
        bean.put("oja", "woja");
        Jmx jmx = apiJmx();

        String json = jmx.discovery(
                jmx.query("test", "test:type=TestJmx,*", "name", "type").get("StrMap").getValueAs("oja", "val"));

        assertTrue(json, json.contains("{#VAL}"));
        assertTrue(json, json.contains("woja"));
    }

    @Test
    public void testJmxRegisterStatsSetsDescriptions() throws Exception {
        Map<String, String> descs = new HashMap<String, String>();
        descs.put("foo", "Foo statistic");

        apiJmx().registerStats("test", "test:name=Stats,type=Stats", "stats", "Some stats", descs);

        Object stats = apiJmx().get("test", "test:name=Stats,type=Stats", "stats");
        assertTrue(stats instanceof MethodCallStatistics);
        assertEquals("Foo statistic", ((MethodCallStatistics) stats).getMethodCallStatistic("foo").getDescription());
    }

    @Test
    public void testJmxRegisterStatsAcceptsNullDescriptions() throws Exception {
        apiJmx().registerStats("test", "test:name=Stats2,type=Stats", "stats", "Some stats", null);

        assertTrue(apiJmx().get("test", "test:name=Stats2,type=Stats", "stats") instanceof MethodCallStatistics);
    }

    @Test
    public void testJmxDiscoveryRejectsForeignQueryImplementation() {
        JmxQuery foreign = new JmxQuery() {
            public JmxQuery get(Object... path) { return this; }
            public JmxQuery listAs(String regex, String name) { return this; }
            public JmxQuery getValueAs(Object attr, String name) { return this; }
        };
        try {
            apiJmx().discovery(foreign);
            fail("only agent queries are accepted");
        } catch (ClassCastException e) {
            // expected
        }
    }

    private static void assertConstantsEqual(Class<?> api, Class<?> core) throws Exception {
        int checked = 0;
        for (Field f : api.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            Field cf = core.getDeclaredField(f.getName());
            assertEquals("constant " + f.getName(), cf.get(null), f.get(null));
            checked++;
        }
        assertTrue("constants should be compared", checked > 0);
    }
}
