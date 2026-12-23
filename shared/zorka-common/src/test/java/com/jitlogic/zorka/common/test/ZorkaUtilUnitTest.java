/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU Lesser General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.common.test;


import com.jitlogic.zorka.common.stats.MethodCallStatistic;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Assert;
import org.junit.Test;

import javax.xml.crypto.dom.DOMCryptoContext;
import java.util.Random;

import static com.jitlogic.zorka.common.util.ZorkaUtil.ipv4;
import static org.junit.Assert.*;

// TODO move this test to zorka-common some day

public class ZorkaUtilUnitTest {

    public static class TestCallStatistic extends MethodCallStatistic {
        public TestCallStatistic(String name) {
            super(name);
        }
    }

    @Test
    public void testInstanceOf1() throws Exception {
        assertTrue("immediate implements",
                ZorkaUtil.instanceOf(MethodCallStatistic.class, "com.jitlogic.zorka.common.stats.ZorkaStat"));
    }

    @Test
    public void testInstanceOf2() throws Exception {
        assertTrue("subinterface implements",   // TODO find better example (as this one doesn't matter anymore)
                ZorkaUtil.instanceOf(MethodCallStatistic.class, "com.jitlogic.zorka.common.stats.ZorkaStat"));
    }

    @Test
    public void testInstanceOf3() throws Exception {
        assertTrue("superclass implements subinterface", // TODO find better example (as this one doesn't matter anymore)
                ZorkaUtil.instanceOf(TestCallStatistic.class, "com.jitlogic.zorka.common.stats.ZorkaStat"));
    }

    @Test
    public void testInstanceOf4() throws Exception {
        assertFalse("should not implement",
                ZorkaUtil.instanceOf(MethodCallStatistic.class, "com.jitlogic.zorka.common.stats.ValGetter"));
    }

    @Test
    public void testInstanceOf5() throws Exception {
        assertTrue("immediate implements",
                ZorkaUtil.instanceOf(MethodCallStatistic.class, "com.jitlogic.zorka.common.stats.MethodCallStatistic"));
    }

    @Test
    public void testHexUnhex() throws Exception {
        byte[] b1 = new byte[32];
        new Random().nextBytes(b1);
        String s = ZorkaUtil.hex(b1);
        byte[] b2 = ZorkaUtil.hex(s);
        assertArrayEquals(b1, b2);
    }

    @Test
    public void testGenRestoreCryptKey() {
        String k = ZorkaUtil.generateKey();
        byte[][] kv = ZorkaUtil.parseKey(k);
        assertTrue(k.startsWith(ZorkaUtil.hex(kv[0])));
        assertTrue(k.endsWith(ZorkaUtil.hex(kv[1])));
    }

    @Test
    public void testCoerceToByte() {
        assertEquals(Byte.valueOf((byte) 2), ZorkaUtil.coerce((byte) 2, Byte.TYPE));
        assertEquals(Byte.valueOf((byte) 7), ZorkaUtil.coerce(7L, Byte.class));
        assertEquals(Byte.valueOf((byte) 3), ZorkaUtil.coerce(3.9, Byte.TYPE));
        assertEquals(Byte.valueOf((byte) 12), ZorkaUtil.coerce(" 12 ", Byte.class));
    }

    @Test(expected = NumberFormatException.class)
    public void testCoerceOutOfRangeStringToByteIsRejected() {
        ZorkaUtil.coerce("300", Byte.TYPE);
    }

    @Test(expected = NumberFormatException.class)
    public void testCoerceNonNumericStringToByteIsRejected() {
        ZorkaUtil.coerce("x", Byte.TYPE);
    }

    @Test
    public void testCoerceToChar() {
        assertEquals(Character.valueOf('a'), ZorkaUtil.coerce('a', Character.TYPE));
        assertEquals(Character.valueOf('a'), ZorkaUtil.coerce('a', Character.class));
        assertEquals(Character.valueOf('z'), ZorkaUtil.coerce("z", Character.TYPE));
        assertEquals(Character.valueOf(' '), ZorkaUtil.coerce(" ", Character.class));
        assertEquals(Character.valueOf('A'), ZorkaUtil.coerce(65, Character.TYPE));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testCoerceLongStringToCharIsRejected() {
        ZorkaUtil.coerce("ab", Character.TYPE);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testCoerceEmptyStringToCharIsRejected() {
        ZorkaUtil.coerce("", Character.TYPE);
    }

    @Test
    public void testIpv4Normalization() throws Exception {
        assertEquals("127.0.0.1", ipv4("127.0.0.1", "1.2.3.4"));
        assertEquals("127.0.0.1", ipv4("/127.0.0.1", "1.2.3.4"));
        assertEquals("127.0.0.1", ipv4("foobar", "127.0.0.1"));
    }

    /** {@code getMessage} throws. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    private static Object throwingToString(final RuntimeException e) {
        return new Object() {
            @Override
            public String toString() {
                throw e;
            }
        };
    }

    @Test
    public void testCastStringOfAnObjectWhoseToStringThrows() {
        Assert.assertEquals("<ERR: boom>", ZorkaUtil.castString(throwingToString(new IllegalStateException("boom"))));
        Assert.assertEquals("<ERR: null>", ZorkaUtil.castString(throwingToString(new Hostile())));
    }

    @Test
    public void testCastStringOfAnObjectWhoseToStringReturnsNull() {
        Assert.assertEquals("null", ZorkaUtil.castString(nullToString()));
    }

    private static Object nullToString() {
        return new Object() {
            @Override
            public String toString() {
                return null;
            }
        };
    }

    @Test
    public void testLcastIntKeepsStringsInIntRange() {
        assertEquals(Integer.valueOf(Integer.MAX_VALUE), ZorkaUtil.lcastInt("2147483647"));
        assertEquals(Integer.valueOf(Integer.MIN_VALUE), ZorkaUtil.lcastInt("-2147483648"));
        assertEquals(Integer.valueOf(8080), ZorkaUtil.lcastInt("8080"));
        assertEquals(Integer.valueOf(-1), ZorkaUtil.lcastInt("-1"));
        assertEquals(Integer.valueOf(8080), ZorkaUtil.lcastInt(8080));
    }

    @Test
    public void testLcastIntGivesNullForStringOutsideIntRange() {
        assertNull(ZorkaUtil.lcastInt("2147483648"));
        assertNull(ZorkaUtil.lcastInt("-2147483649"));
        assertNull(ZorkaUtil.lcastInt("9999999999"));
        assertNull(ZorkaUtil.lcastInt("-9999999999"));
    }

    @Test
    public void testLcastIntGivesNullForOtherText() {
        assertNull(ZorkaUtil.lcastInt("12345678901"));
        assertNull(ZorkaUtil.lcastInt("abc"));
        assertNull(ZorkaUtil.lcastInt(""));
        assertNull(ZorkaUtil.lcastInt(null));
    }

    @Test
    public void testUrlEncodePercentEncodesUtf8Bytes() {
        Assert.assertEquals("za%C5%BC%C3%B3%20%C2%A7%E2%82%AC%09", ZorkaUtil.urlEncode("za\u017c\u00f3 \u00a7\u20ac\t"));
        Assert.assertEquals("%F0%9F%98%80", ZorkaUtil.urlEncode("\ud83d\ude00"));
        Assert.assertEquals("%01", ZorkaUtil.urlEncode("\u0001"));
    }

    @Test
    public void testUrlEncodeKeepsOnlyUnreservedCharacters() {
        Assert.assertEquals("aZ09-._~", ZorkaUtil.urlEncode("aZ09-._~"));
        Assert.assertEquals("%2B%26%3D%25%24", ZorkaUtil.urlEncode("+&=%$"));
        Assert.assertEquals("", ZorkaUtil.urlEncode(null));
        Assert.assertEquals("", ZorkaUtil.urlEncode(""));
    }

    @Test
    public void testHexOfLongsAsFormatterWritesThem() {
        Random random = new Random(20261223);
        long[] values = new long[1007];
        long[] fixed = {0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 0xfL, 0x00000000463ac35cL};
        System.arraycopy(fixed, 0, values, 0, fixed.length);
        for (int i = fixed.length; i < values.length; i++) values[i] = random.nextLong();

        for (int i = 0; i < values.length; i++) {
            long a = values[i], b = values[values.length - 1 - i];
            assertEquals(String.format("%016x", a), ZorkaUtil.hex(a));
            assertEquals(String.format("%016x%016x", a, b), ZorkaUtil.hex(a, b));
        }
    }

    @Test
    public void testHexByteHasTwoDigits() {
        for (int i = 0; i < 256; i++) {
            assertEquals(String.format("%02x", i), ZorkaUtil.hexByte(i));
        }
    }
}
