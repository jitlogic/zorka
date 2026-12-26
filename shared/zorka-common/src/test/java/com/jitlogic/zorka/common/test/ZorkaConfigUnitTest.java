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
package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaConfigException;
import org.junit.Test;

import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Substitution of ${...} references in configuration values: a '$' or a backslash in the
 * substituted value or default is taken literally, and the default is everything after
 * the first colon (it may contain colons and may be empty). Integer settings (parseInt) that
 * do not fit in an int get the default, the same as values that are not numbers.
 */
public class ZorkaConfigUnitTest {

    private static ZorkaConfig configWithHome(String home) {
        Properties p = new Properties();
        p.setProperty("home", home);
        p.setProperty("log", "${&home}/log");
        return new ZorkaConfig(p);
    }

    private static void assertValue(String home) {
        ZorkaConfig cfg = configWithHome(home);
        assertEquals("get(log) with home=" + home, home + "/log", cfg.get("log"));
        assertEquals("formatCfg with home=" + home, home + "/log", cfg.formatCfg("${home}/log"));
    }

    private static void assertDefault(String def) {
        Properties p = new Properties();
        p.setProperty("p", "${&none:" + def + "}/log");
        ZorkaConfig cfg = new ZorkaConfig(p);
        assertEquals("get(p) with default=" + def, def + "/log", cfg.get("p"));
        assertEquals("formatCfg with default=" + def, def + "/log", cfg.formatCfg("${none:" + def + "}/log"));
    }

    @Test
    public void testWindowsPathValue() {
        assertValue("C:\\zorka");
    }

    @Test
    public void testDollarValue() {
        assertValue("a$b");
    }

    @Test
    public void testDollarDigitValue() {
        assertValue("x$1");
    }

    @Test
    public void testTrailingBackslashValue() {
        assertValue("dir\\");
    }

    @Test
    public void testDoubledBackslashValueStaysDoubled() {
        // Two backslash characters in the value are kept as they are.
        assertValue("C:\\\\zorka");
    }

    @Test
    public void testDollarDefault() {
        assertDefault("a$b");
    }

    @Test
    public void testDollarDigitDefault() {
        assertDefault("x$1");
    }

    @Test
    public void testBackslashDefault() {
        assertDefault("dir\\log");
    }

    @Test
    public void testTrailingBackslashDefault() {
        assertDefault("dir\\");
    }

    /** Property {@code p} is set to the given text; home is "H" and "none" is not set. */
    private static void assertGet(String text, String expected) {
        Properties props = new Properties();
        props.setProperty("home", "H");
        props.setProperty("p", text);
        ZorkaConfig cfg = new ZorkaConfig(props);
        assertEquals("get(p) with text=" + text, expected, cfg.get("p"));
        assertEquals("formatCfg with text=" + text, expected, cfg.formatCfg(text));
    }

    @Test
    public void testDefaultWithColonAndBackslash() {
        assertGet("${&none:C:\\zorka}/log", "C:\\zorka/log");
    }

    @Test
    public void testDefaultUrlWithPort() {
        assertGet("${&none:http://h:8080/x}", "http://h:8080/x");
    }

    @Test
    public void testEmptyDefaultOfUnsetProperty() {
        assertGet("${&none:}/log", "/log");
    }

    @Test
    public void testEmptyDefaultOfSetProperty() {
        assertGet("${&home:}/log", "H/log");
    }

    @Test
    public void testParseIntTooLargeGetsDefault() {
        assertEquals(5, ZorkaConfig.parseInt("99999999999", 5, "test.key"));
    }

    @Test
    public void testParseIntJustAboveMaxGetsDefault() {
        assertEquals(5, ZorkaConfig.parseInt("2147483648", 5, "test.key"));
    }

    @Test(expected = ZorkaConfigException.class)
    public void testParseIntTooLargeWithoutDefaultThrows() {
        ZorkaConfig.parseInt("99999999999", null, "test.key");
    }

    @Test
    public void testParseIntMaxValueKept() {
        assertEquals(Integer.MAX_VALUE, ZorkaConfig.parseInt("2147483647", 5, "test.key"));
    }

    @Test
    public void testParseIntZeroKept() {
        assertEquals(0, ZorkaConfig.parseInt("0", 5, "test.key"));
    }

    @Test
    public void testParseIntValueWithDefaultKept() {
        assertEquals(10, ZorkaConfig.parseInt("10", 5, "test.key"));
    }

    @Test
    public void testParseIntNullGetsDefault() {
        assertEquals(5, ZorkaConfig.parseInt(null, 5, "test.key"));
    }

    @Test
    public void testParseIntNonNumberGetsDefault() {
        assertEquals(5, ZorkaConfig.parseInt("abc", 5, "test.key"));
    }

    @Test
    public void testParseIntNegativeGetsDefault() {
        assertEquals(5, ZorkaConfig.parseInt("-1", 5, "test.key"));
    }

    @Test
    public void testParseIntLeadingZerosFitGetsValue() {
        assertEquals(5, ZorkaConfig.parseInt("00000000005", 7, "test.key"));
    }

    @Test
    public void testBoolValueOfTheWordsForTrueAndFalse() {
        for (String on : new String[]{"true", "yes", "TRUE", "Yes", " yes ", "\ttrue\n"}) {
            assertEquals(on, Boolean.TRUE, ZorkaConfig.boolValue(on));
        }
        for (String off : new String[]{"false", "no", "False", "NO", " no ", "\tfalse\n"}) {
            assertEquals(off, Boolean.FALSE, ZorkaConfig.boolValue(off));
        }
    }

    @Test
    public void testBoolValueOfAnythingElseIsNull() {
        for (String text : new String[]{"maybe", "on", "off", "1", "0", "", "  ", null}) {
            assertNull(text, ZorkaConfig.boolValue(text));
        }
    }
}
