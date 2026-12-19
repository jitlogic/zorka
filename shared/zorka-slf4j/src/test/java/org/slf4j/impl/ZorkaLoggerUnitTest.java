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

package org.slf4j.impl;

import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;

public class ZorkaLoggerUnitTest {

    private Properties props(String...props) {
         Properties rslt = new Properties();
         for (int i = 1; i < props.length; i+=2) {
             rslt.put(props[i-1],props[i]);
         }
         return rslt;
    }

    @Before
    public void resetLogger() {
        ZorkaLoggerFactory.getInstance().shutdown();
    }

    @Test
    public void testParseAndConfigureLogLevels() {
        ZorkaLoggerFactory lf = ZorkaLoggerFactory.getInstance();

        ZorkaTrapperLogger l1 = (ZorkaTrapperLogger)lf.getLogger("com.myapp.SomeClass");
        ZorkaTrapperLogger l2 = (ZorkaTrapperLogger)lf.getLogger("com.myapp.buggy.OtherClass");
        ZorkaTrapperLogger l3 = (ZorkaTrapperLogger)lf.getLogger("com.myapp.buggy.Some");

        assertEquals(20, l1.getLogLevel());
        assertEquals(20, l2.getLogLevel());
        assertEquals(20, l3.getLogLevel());

        lf.configure(props(
                "log", "ERROR",
                "log.com.myapp", "WARN",
                "log.com.myapp.buggy", "DEBUG",
                "log.com.myapp.buggy.Some", "TRACE"));

        assertEquals(30, l1.getLogLevel());
        assertEquals(10, l2.getLogLevel());
        assertEquals(0, l3.getLogLevel());

        List<ZorkaLoggerFactory.LogLevel> ll = lf.getLogLevels();

        assertEquals(0, ll.get(0).getLevel());
        assertEquals("com.myapp.buggy.Some", ll.get(0).getPrefix());

        assertEquals(10, ll.get(1).getLevel());
        assertEquals("com.myapp.buggy", ll.get(1).getPrefix());

        assertEquals(30, ll.get(2).getLevel());
        assertEquals("com.myapp", ll.get(2).getPrefix());

        ZorkaTrapperLogger l4 = (ZorkaTrapperLogger)lf.getLogger("com.jitlogic.YetAnotherClass");
        assertEquals(40, l4.getLogLevel());
    }

    @Test
    public void testLogginAtVariousLogLevels() {

        ZorkaLoggerFactory lf = ZorkaLoggerFactory.getInstance();

        ZorkaTrapperLogger l1 = (ZorkaTrapperLogger)lf.getLogger("org.myapp.SomeClass");
        ZorkaTrapperLogger l2 = (ZorkaTrapperLogger)lf.getLogger("org.myapp.buggy.OtherClass");
        ZorkaTrapperLogger l3 = (ZorkaTrapperLogger)lf.getLogger("org.myapp.buggy.Some");
        ZorkaTrapperLogger l4 = (ZorkaTrapperLogger)lf.getLogger("org.jitlogic.YetAnotherClass");

        lf.configure(props(
                "log", "ERROR",
                "log.org.myapp", "WARN",
                "log.org.myapp.buggy", "DEBUG",
                "log.org.myapp.buggy.Some", "TRACE"));

        MemoryTrapper mt = (MemoryTrapper)lf.getTrapper();

        l1.trace("OJA!");
        assertEquals(0, mt.drain().size());
        l1.info("OJA!");
        assertEquals(0, mt.drain().size());
        l1.warn("OJA!");
        assertEquals(1, mt.drain().size());
        l1.error("OJA!");
        assertEquals(1, mt.drain().size());

        l3.trace("OJA!");
        assertEquals(1, mt.drain().size());
        l3.error("OJA!");
        assertEquals(1, mt.drain().size());

        l4.warn("OJA!");
        assertEquals(0, mt.drain().size());
        l4.error("OJA!");
        assertEquals(1, mt.drain().size());
    }

    @Test
    public void testFormatSlfArgs() {
        assertEquals("foo", ZorkaTrapperLogger.format("foo", new Object[]{}));
        assertEquals("a1b2c3d", ZorkaTrapperLogger.format("a{}b{}c{}d", new Object[]{1, 2, 3}));
        assertEquals("a1b2cd", ZorkaTrapperLogger.format("a{}b{}c{}d", new Object[]{1, 2}));
    }

    @Test
    public void testFormatSlfArgsLiteral() {
        assertEquals("a x$y b c:\\d", ZorkaTrapperLogger.format("a {} b {}", new Object[]{"x$y", "c:\\d"}));
        assertEquals("$1", ZorkaTrapperLogger.format("{}", new Object[]{"$1"}));
        assertEquals("end\\", ZorkaTrapperLogger.format("{}", new Object[]{"end\\"}));
        assertEquals("com.foo:type=Outer$Inner", ZorkaTrapperLogger.format("{}", new Object[]{"com.foo:type=Outer$Inner"}));
        assertEquals("null", ZorkaTrapperLogger.format("{}", new Object[]{null}));
    }

    private static class ThrowingToString {
        @Override
        public String toString() {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    public void testFormatArgWhoseToStringThrows() {
        assertEquals("a [toString() failed: java.lang.IllegalStateException] b 2",
                ZorkaTrapperLogger.format("a {} b {}", new Object[]{new ThrowingToString(), 2}));
    }

    @Test
    public void testFormattedLogsLiteralArgs() {
        ZorkaLoggerFactory lf = ZorkaLoggerFactory.getInstance();
        ZorkaTrapperLogger l1 = (ZorkaTrapperLogger)lf.getLogger("org.myapp.SomeClass");
        MemoryTrapper mt = (MemoryTrapper)lf.getTrapper();

        l1.error("x {}", "a$b");
        assertEquals("x a$b", mt.drain().get(0).getMsg());
    }

    @Test
    public void testFormattedLogs() {
        ZorkaLoggerFactory lf = ZorkaLoggerFactory.getInstance();
        ZorkaTrapperLogger l1 = (ZorkaTrapperLogger)lf.getLogger("org.myapp.SomeClass");
        MemoryTrapper mt = (MemoryTrapper)lf.getTrapper();

        l1.error("Error {}", "terror");
        assertEquals("Error terror", mt.drain().get(0).getMsg());
    }
}
