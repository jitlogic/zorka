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

import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.core.UtilLib;
import com.jitlogic.zorka.core.util.ObjectDumper;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
}
