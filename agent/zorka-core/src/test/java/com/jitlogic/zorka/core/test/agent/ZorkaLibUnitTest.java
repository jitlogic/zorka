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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.ZorkaConfigException;
import com.jitlogic.zorka.core.UtilLib;
import com.jitlogic.zorka.core.util.ObjectDumper;
import com.jitlogic.zorka.core.test.support.TableJmx;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import javax.management.openmbean.InvalidKeyException;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.*;

public class ZorkaLibUnitTest extends ZorkaFixture {

    @Test
    public void testRegisterTwoNamesAndListOnlyNames() throws Exception {
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test1", "a", "a");
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test2", "a", "a");

        String[] s = zorka.ls("test", "test:type=ZorkaLib,*").split("\n");

        assertEquals(2, s.length);
        assertEquals("test:type=ZorkaLib,name=test1 -> test:type=ZorkaLib,name=test1", s[0]);
        assertEquals("test:type=ZorkaLib,name=test2 -> test:type=ZorkaLib,name=test2", s[1]);
    }


    @Test
    public void testRegisterOneNameWithTwoAttributesAndListThem() throws Exception {
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test1", "a", "aaa");
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test1", "b", "bbb");

        String[] s = zorka.ls("test", "test:type=ZorkaLib,*", "*").split("\n");

        assertEquals(2, s.length);

        assertEquals("test:type=ZorkaLib,name=test1: a -> aaa", s[0]);
    }


    @Test
    public void testRegisterAndListKeyValueHashMap() throws Exception {
        Map<String, String> map = new HashMap<String, String>();
        map.put("a", "aaa");
        map.put("b", "bbb");
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test1", "map", map, "Some map.");

        String[] s = zorka.ls("test", "test:type=ZorkaLib,*", "map", "**").split("\n");

        assertEquals(2, s.length);
        assertEquals("test:type=ZorkaLib,name=test1: map.a -> aaa", s[0]);
        assertEquals("test:type=ZorkaLib,name=test1: map.b -> bbb", s[1]);
    }


    @Test
    public void testRegisterAndListListItems() throws Exception {
        List<String> lst = Arrays.asList("aaa", "bbb");
        zorka.registerAttr("test", "test:type=ZorkaLib,name=test1", "lst", lst, "Some list.");

        String[] s = zorka.ls("test", "test:type=ZorkaLib,*", "lst", "*").split("\n");

        assertEquals(2, s.length);
        assertEquals("test:type=ZorkaLib,name=test1: lst.0 -> aaa", s[0]);
        assertEquals("test:type=ZorkaLib,name=test1: lst.1 -> bbb", s[1]);
    }


    @Test
    public void testLoadCfgZorkaFn() throws Exception {
        ObjectInspector.setField(config, "homeDir", getClass().getResource("/conf").getPath());
        zorka.loadCfg("test.properties");
        assertEquals("oja", config.getProperties().getProperty("test.prop"));
    }


    @Test
    public void testObjectDumperOnJmxObject() throws Exception {
        mBeanServerRegistry.register("java", java.lang.management.ManagementFactory.getPlatformMBeanServer(), null);
        Object obj = zorka.jmx("java", "java.lang:type=Runtime");
        String s = ObjectDumper.objectDump(obj);
        assertTrue(s, s != null && s.length() > 100);
    }


    @Test
    public void testChecksumFunctions() {
        assertEquals("db1720a5", util.crc32sum("ABCD"));
        assertEquals("db17", util.crc32sum("ABCD", 4));
        assertEquals("cb08ca4a7bb5f9683c19133a84872ca7", util.md5sum("ABCD"));
        assertEquals("fb2f85c88567f3c8ce9b799c7c54642d0c7b41f6", util.sha1sum("ABCD"));
    }

    @Test
    public void testInvokeJmxOps() throws Exception {
        makeTestJmx("test:type=ZorkaLib,name=test1", 1, 1);

        assertEquals("Hello world", zorka.jmxc("test", "test:type=ZorkaLib,name=test1", "someOp", ""));
        assertEquals("Hello borg", zorka.jmxc("test", "test:type=ZorkaLib,name=test1", "someOp", "T", "borg"));
        assertEquals("Hello J23", zorka.jmxc("test", "test:type=ZorkaLib,name=test1", "someOp", "Ti", "J", "23"));
    }

    @Test
    public void testJmxListGivesNullForATableKeyOrColumnThatIsNotThere() throws Exception {
        TableJmx.registerTables(testMbs);

        List<Object> values = zorka.jmxList(Arrays.<Object>asList("test", "test:type=Table,*", "Table", "a", "v"));

        assertEquals(4, values.size());
        assertEquals(1, Collections.frequency(values, "va"));
        assertEquals(3, Collections.frequency(values, null));
        assertNull(zorka.jmx("test", "test:type=Table,name=twoParts", "Table", "a", "v"));
        assertNull(zorka.jmx("test", "test:type=Table,name=noColumn", "Table", "a", "v"));
    }

    @Test
    public void testJmxListRestoresContextClassLoader() throws Exception {
        TableJmx.registerTables(testMbs);
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        mBeanServerRegistry.register("loaded", testMbs, new URLClassLoader(new URL[0]));
        try {
            String one = "test:type=Table,name=one";
            assertEquals(Arrays.<Object>asList("va"),
                    zorka.jmxList(Arrays.<Object>asList("loaded", one, "Row", "v")));
            assertSame(before, Thread.currentThread().getContextClassLoader());

            try {
                zorka.jmxList(Arrays.<Object>asList("loaded", one, "Row", "nosuch"));
                fail("a CompositeData below no table still throws for a column it does not have");
            } catch (InvalidKeyException e) {
                assertSame(before, Thread.currentThread().getContextClassLoader());
            }
        } finally {
            Thread.currentThread().setContextClassLoader(before);
            mBeanServerRegistry.unregister("loaded");
        }
    }

    @Test
    public void testEncryptDecryptPasswd() {
        UtilLib util = new UtilLib();
        String enc = util.pwdenc("foobar");
        String dec = util.pwddec(enc);
        assertEquals("foobar", dec);
        assertEquals("bork", util.pwddec("bork"));
    }

    /** The value was made while {@code pwdenc} still took the bytes of the platform charset. */
    @Test
    public void testDecryptAsciiPasswordEncryptedEarlier() {
        assertEquals("foobar", new UtilLib().pwddec(
                "ENC:c0bab1f0a7f2575ad93ceb6280a7f5f9740571e543243dadc6b12c0abcb2c0c3"));
    }

    /** Takes the home directory away, as for a configuration built from layers. */
    private void dropHomeDirectory() {
        ObjectInspector.setField(config, "homeDir", null);
        config.getProperties().remove("zorka.log.dir");
    }

    @Test
    public void fileTrappersWithoutHomeDirectoryNeedTheLogDirectoryTheyRefer() {
        dropHomeDirectory();
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        String path = "${zorka.log.dir}/x.log";
        try {
            zorka.rollingFileTrapper("x", "INFO", path, 2, 1024, false);
            fail("rolling trapper created");
        } catch (ZorkaConfigException e) {
            assertEquals("File trapper 'x' has no effect: there is no home directory. Set zorka.log.dir. (val="
                    + path + ")", e.getMessage());
        }
        try {
            zorka.dailyFileTrapper("y", ZorkaLogLevel.INFO, path, false);
            fail("daily trapper created");
        } catch (ZorkaConfigException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("File trapper 'y' has no effect"));
        }
        assertEquals(errors + 2, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertFalse(new File("${zorka.log.dir}").exists());
    }

    @Test
    public void fileTrappersFindTheMissingLogDirectoryBehindOtherKeysAndForms() {
        dropHomeDirectory();
        config.getProperties().setProperty("my.log", "${zorka.log.dir}/b.log");
        String[] paths = {"${my.log}", "${&my.log}", "${&zorka.log.dir}/x.log", "${my.dir|zorka.log.dir}/x.log"};
        for (String path : paths) {
            try {
                zorka.rollingFileTrapper("r" + path, "INFO", path, 2, 1024, false);
                fail("rolling trapper created: " + path);
            } catch (ZorkaConfigException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("Set zorka.log.dir."));
            }
            try {
                zorka.dailyFileTrapper("d" + path, ZorkaLogLevel.INFO, path, false);
                fail("daily trapper created: " + path);
            } catch (ZorkaConfigException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("Set zorka.log.dir."));
            }
        }
    }

    @Test
    public void aDefaultInThePathReplacesTheMissingLogDirectory() {
        dropHomeDirectory();
        try {
            zorka.rollingFileTrapper("a", "INFO", "${zorka.log.dir:" + tmpDir + "/dflt}/a.log", 2, 1024, false);

            assertTrue(new File(tmpDir, "dflt/a.log").isFile());
        } finally {
            zorka.shutdown();
        }
    }

    @Test
    public void fileTrappersWithoutHomeDirectoryWriteToTheGivenPath() {
        dropHomeDirectory();
        config.getProperties().setProperty("zorka.log.dir", tmpDir + "/logs");
        try {
            zorka.rollingFileTrapper("a", "INFO", "${zorka.log.dir}/a.log", 2, 1024, false);
            zorka.dailyFileTrapper("b", ZorkaLogLevel.INFO, tmpDir + "/daily/b.log", false);
            zorka.rollingFileTrapper("c", "INFO", new File(tmpDir, "made/${zorka.log.dir}.log"), 2, 1024, false);

            assertTrue(new File(tmpDir, "logs/a.log").isFile());
            assertEquals(1, new File(tmpDir, "daily").list().length);
            assertTrue("a File is taken as it is", new File(tmpDir, "made/${zorka.log.dir}.log").isFile());
        } finally {
            zorka.shutdown();
        }
    }

    @Test
    public void testLoadCfgWithoutHomeDirectoryTakesThePathAsGiven() throws Exception {
        String path = new File(getClass().getResource("/conf/test.properties").toURI()).getPath();
        dropHomeDirectory();

        assertNotNull(zorka.loadCfg(path));
        assertEquals("oja", config.getProperties().getProperty("test.prop"));
        assertNotNull(zorka.loadCfg(new Properties(), path, true));
    }
}
