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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import  static org.junit.Assert.*;

public class AgentConfigUnitTest extends ZorkaFixture {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Before
    public void setTestProps() {
        config.getProperties().setProperty("test.int", " 10 ");
        config.getProperties().setProperty("test.broken", "oja!");
        config.getProperties().setProperty("test.space", "  ");
        config.getProperties().setProperty("test.lst", "  oja!,  oje! ");
        config.getProperties().setProperty("ten.bytes", "10");
        config.getProperties().setProperty("one.kilobyte", "1k");
        config.getProperties().setProperty("ten.megabytes", "10M");

        Map<String,String> m = new HashMap();
        m.putAll((Map<String,String>)util.getField(config, "sysenv"));
        m.put("FOO", "BAR");
        util.setField(config, "sysenv", m);
    }


    @Test
    public void testParseIntPropsViaZorkaLib() {
        assertEquals((Integer) 10, zorka.intCfg("test.int"));
        assertEquals((Integer)10, zorka.intCfg("test.int", 30));
        assertEquals(null, zorka.intCfg("test.broken"));
        assertEquals((Integer)20, zorka.intCfg("test.broken", 20));
        assertEquals(null, zorka.intCfg("test.missing"));
    }


    @Test
    public void testParseLongPropsViaZorkaLib() {
        assertEquals((Long)10L, zorka.longCfg("test.int"));
        assertEquals((Long)10L, zorka.longCfg("test.int", 30L));
        assertEquals(null, zorka.longCfg("test.broken"));
        assertEquals((Long)20L, zorka.longCfg("test.broken", 20L));
        assertEquals(null, zorka.longCfg("test.missing"));
    }


    @Test
    public void testParseStringPropsViaZorkaLib() {
        assertEquals(null, zorka.stringCfg("test.missing"));
        assertEquals("", zorka.stringCfg("test.space"));
        assertEquals("oja!", zorka.stringCfg("test.missing", "oja!"));
    }


    @Test
    public void testParseListPropsViaZorkaLib() {
        assertEquals(new ArrayList<String>(), zorka.listCfg("test.missing"));
        assertEquals(new ArrayList<String>(), zorka.listCfg("test.space"));
        assertEquals(Arrays.asList("oja!"), zorka.listCfg("test.broken"));
        assertEquals(Arrays.asList("oja!", "oje!"), zorka.listCfg("test.lst"));
    }

    @Test
    public void testParseKiloProps() {
        assertEquals((Long)10L, zorka.kiloCfg("ten.bytes"));
        assertEquals((Long)1024L, zorka.kiloCfg("one.kilobyte"));
        assertEquals((Long)10485760L, zorka.kiloCfg("ten.megabytes"));
    }

    @Test
    public void testParseEnvVar() {
        config.getProperties().put("test.foo", "${$FOO}");
        assertEquals("BAR", zorka.stringCfg("test.foo"));
    }

    @Test
    public void testParseEnvVarNonExistent() {
        config.getProperties().put("test.foo1", "${$FOO1}r");
        assertEquals("${$FOO1}r", zorka.stringCfg("test.foo1")); // TODO should this expand to null/empty ?
    }

    @Test
    public void testParseEnvVarNonExistentWithDefVal() {
        config.getProperties().put("test.foo1", "${$FOO1:ba}r");
        assertEquals("bar", zorka.stringCfg("test.foo1"));
    }

    @Test
    public void testParseSysProp() {
        config.getProperties().put("test.bar", "${@sys.bar}");
        System.setProperty("sys.bar", "foo");
        assertEquals("foo", zorka.stringCfg("test.bar"));
    }

    @Test
    public void testParseSysPropNonExistentWithDefVal() {
        config.getProperties().put("test.bar1", "${@sys.bar1:ooo}");
        assertEquals("ooo", zorka.stringCfg("test.bar1"));
    }

    @Test
    public void testParseCfgVal() {
        config.getProperties().put("test.foo", "bar");
        config.getProperties().put("test.bar", "${&test.foo}");
        assertEquals("bar", zorka.stringCfg("test.bar"));
    }

    @Test
    public void testParseListCfg() {
        config.getProperties().setProperty("test.lst", "a, b, c, d");
        assertEquals(Arrays.asList("a","b","c","d"), config.listCfg("test.lst"));
    }

    @Test
    public void testParseMapCfg() {
        config.getProperties().setProperty("test.map.a", "1");
        config.getProperties().setProperty("test.map.b", "2");
        config.getProperties().setProperty("test.map.c", "3");

        assertEquals(
            ZorkaUtil.map("a", "1", "b", "2", "c", "3", "d", "4"),
            config.mapCfg("test.map", "c", "5", "d", "4"));
    }

    @Test
    public void testStartAndIncludeProperties() throws Exception {
        URL url = getClass().getResource("/cfgp");
        AgentConfig config = new AgentConfig(url.getPath());
        assertEquals("foo", config.stringCfg("some.prop", null));
        assertEquals("bar", config.stringCfg("other.prop", null));
        assertEquals("baz", config.stringCfg("another.prop", null));
    }

    @Test
    public void testHomeDirectoryConfigurationOverBundledDefaults() throws Exception {
        File home = tmp.newFolder("home");
        File included = tmp.newFile("included.properties");
        write(included, "test.included = yes\nzorka.req.queue = 66\n");
        write(new File(home, "zorka.properties"), "zorka.req.threads = 9\nzorka.req.queue = 65\n"
                + "zorka.home.dir = elsewhere\ninclude = " + included.getPath() + "\n");

        AgentConfig config = new AgentConfig(home.getPath());

        assertEquals(home.getPath(), config.getHomeDir());
        assertEquals(home.getPath(), config.get("zorka.home.dir"));
        assertEquals("9", config.get("zorka.req.threads"));
        assertEquals("66", config.get("zorka.req.queue"));
        assertEquals("10000", config.get("zorka.req.timeout"));
        assertEquals("yes", config.get("test.included"));
        assertEquals(new File(home, "log").getPath(), config.get("zorka.log.dir"));
        assertEquals(new File(home, "tuner"), config.homeFile("tuner"));

        write(new File(home, "zorka.properties"), "zorka.req.threads = 10\n");
        config.reload();

        assertEquals("10", config.get("zorka.req.threads"));
        assertNull(config.get("test.included"));
    }

    private static void write(File f, String text) throws Exception {
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void theEmbeddedSettingsAreEmptyInTheStandaloneAgentWhateverIsConfigured() {
        Properties props = new Properties();
        for (String key : new String[]{"expected", "ownPaths", "own.paths", "tracerExclusions", "metrics", "spans", "traces"}) {
            props.setProperty(key, "metrics,spans,traces");
        }
        AgentConfig config = new AgentConfig(props);

        for (String output : new String[]{"metrics", "spans", "traces"}) {
            assertFalse(output, config.expects(output));
        }
        assertEquals(Collections.emptyList(), config.getOwnPaths());
        assertEquals(Collections.emptyList(), config.getTracerExclusions());
    }

    @Test
    public void theEmbeddedSettingsAreSetOnceAndStayOverAReload() {
        AgentConfig config = new AgentConfig(new Properties());
        Set<String> expected = new HashSet<String>(Arrays.asList("spans", "unknown"));
        config.setEmbedded(expected, Arrays.asList("/zico"), Arrays.asList("100:a.**"));

        expected.add("traces");
        config.reload();

        assertTrue(config.expects(AgentConfig.EXPECTED_SPANS));
        assertFalse("a copy", config.expects(AgentConfig.EXPECTED_TRACES));
        assertFalse(config.expects(AgentConfig.EXPECTED_METRICS));
        assertEquals(Arrays.asList("/zico"), config.getOwnPaths());
        assertEquals(Arrays.asList("100:a.**"), config.getTracerExclusions());
        try {
            config.setEmbedded(expected, Collections.<String>emptyList(), Collections.<String>emptyList());
        } catch (IllegalStateException e) {
            return;
        }
        fail("set a second time");
    }
}
