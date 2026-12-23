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

import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class JsonReadWriteUnitTest {

    public static Object parse(String json) {
        return new JSONReader().read(json);
    }

    public static String unparse(Object obj) {
        return new JSONWriter(false).write(obj);
    }

    public static List lst(Object...obj) {
        List rslt = new ArrayList(obj.length);
        rslt.addAll(Arrays.asList(obj));
        return rslt;
    }

    public static Map map(Object...objs){
        return ZorkaUtil.map(objs);
    }

    @Test
    public void simpleDataParseTest() {
        assertEquals(1L, parse("1"));
        assertEquals(1.23, parse("1.23"));
        assertEquals("abc", parse("\"abc\""));
    }

    @Test
    public void simpleDataUnparseTest() {
        assertEquals("1", unparse(1));
        assertEquals("1.23", unparse(1.23));
        assertEquals("\"abc\"", unparse("abc"));
    }

    @Test
    public void structuredDataParseTest() {
        assertEquals(lst(1L,2L,3L), parse("[1,2,3]"));
        assertEquals(lst("a","b","c"), parse("[\"a\",\"b\",\"c\"]"));
        assertEquals(map("a", 1L, "b", 2L), parse("{\"a\":1,\"b\":2}"));
    }

    public static class Named {
        public String name;
    }

    @Test
    public void emptyObjectReadAsBeanGivesEmptyBean() {
        Named bean = new JSONReader().read("{}", Named.class);
        assertNotNull(bean);
        assertNull(bean.name);
    }

    @Test
    public void trailingCommaInBeanIsAcceptedAsInMap() {
        Named bean = new JSONReader().read("{\"name\":\"x\",}", Named.class);
        assertEquals("x", bean.name);
    }

    @Test
    public void structuredDataUnparseTest() {
        assertEquals("[1,2,3]", unparse(lst(1,2,3)));
        assertEquals("[\"a\",\"b\",\"c\"]", unparse(lst("a","b","c")));
    }

    private static void assertParseFails(String json) {
        try {
            Object rslt = parse(json);
            fail("'" + json + "' parsed as " + rslt);
        } catch (ZorkaRuntimeException e) {
            // expected
        }
    }

    @Test(timeout = 10000)
    public void inputWithoutValueFailsTest() {
        assertParseFails("");
        assertParseFails("garbage");
        assertParseFails("{xyz}");
    }

    @Test(timeout = 10000)
    public void truncatedInputFailsTest() {
        assertParseFails("{");
        assertParseFails("[");
        assertParseFails("{\"a\":[1,");
        assertParseFails("{\"res");
        assertParseFails("\"abc\\");
    }

    private static String repeat(String s, int n) {
        return String.join("", Collections.nCopies(n, s));
    }

    @Test(timeout = 10000)
    public void veryDeepArrayFailsWithoutStackOverflowTest() {
        assertThrows(ZorkaRuntimeException.class, () -> parse(repeat("[", 1000000)));
    }

    @Test(timeout = 10000)
    public void veryDeepObjectFailsWithoutStackOverflowTest() {
        assertThrows(ZorkaRuntimeException.class, () -> parse(repeat("{\"a\":", 1000000)));
    }

    /** A bean that nests in itself. */
    public static class Chain {
        public Chain next;
        public long value;
    }

    private static void assertTooDeep(String json, Class<?> clazz) {
        ZorkaRuntimeException e = assertThrows(ZorkaRuntimeException.class, () -> new JSONReader().read(json, clazz));
        assertTrue(e.getMessage(), e.getMessage().contains("deeper than 64 at position "));
    }

    @Test(timeout = 10000)
    public void arraysNestUpTo64LevelsTest() {
        Object value = parse(repeat("[", 64) + "1" + repeat("]", 64));
        for (int i = 0; i < 64; i++) {
            value = ((List<?>) value).get(0);
        }
        assertEquals(1L, value);

        assertTooDeep(repeat("[", 65) + "1" + repeat("]", 65), Object.class);
    }

    @Test(timeout = 10000)
    public void objectsNestUpTo64LevelsTest() {
        Object value = parse(repeat("{\"a\":", 64) + "1" + repeat("}", 64));
        for (int i = 0; i < 64; i++) {
            value = ((Map<?, ?>) value).get("a");
        }
        assertEquals(1L, value);

        assertTooDeep(repeat("{\"a\":", 65) + "1" + repeat("}", 65), Object.class);
    }

    @Test(timeout = 10000)
    public void beansNestUpTo64LevelsTest() {
        Chain bean = new JSONReader().read(repeat("{\"next\":", 63) + "{\"value\":1}" + repeat("}", 63), Chain.class);
        for (int i = 0; i < 63; i++) {
            bean = bean.next;
        }
        assertEquals(1L, bean.value);

        assertTooDeep(repeat("{\"next\":", 64) + "{\"value\":1}" + repeat("}", 64), Chain.class);
    }

    @Test(timeout = 10000)
    public void siblingContainersDoNotAddDepthTest() {
        List<?> list = (List<?>) parse("[" + repeat("[],{},", 100) + "[]]");
        assertEquals(201, list.size());
    }

    @Test(timeout = 10000)
    public void readerIsReusableAfterTooDeepInputTest() {
        JSONReader reader = new JSONReader();
        assertThrows(ZorkaRuntimeException.class, () -> reader.read(repeat("[", 100)));
        assertEquals(lst(lst(1L)), reader.read(repeat("[", 2) + "1" + repeat("]", 2)));
    }

    // TODO typed serialization & deserialization
}

