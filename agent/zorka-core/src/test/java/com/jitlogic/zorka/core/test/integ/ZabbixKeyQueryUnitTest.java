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

package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyQuery;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ZabbixKeyQueryUnitTest {

    private static List<String> args(ZabbixKeyQuery q) {
        List<String> rslt = new ArrayList<String>();
        for (ZabbixKeyQuery.Arg a : q.args()) {
            rslt.add(a.text());
        }
        return rslt;
    }

    private static ZabbixKeyQuery parse(String req) {
        return ZabbixKeyQuery.parse(req, null);
    }

    private static void assertSyntaxError(String req) {
        try {
            ZabbixKeyQuery.parse(req, null);
            fail("Expected syntax error for: " + req);
        } catch (ZabbixKeyException e) {
            assertEquals("invalid key syntax", e.getMessage());
        }
    }

    @Test
    public void testDoubleUnderscoreIsDot() {
        ZabbixKeyQuery q = parse("zorka__version[]");
        assertEquals("zorka.version", q.name());
        assertTrue(q.args().isEmpty());
    }

    @Test
    public void testNoBracketsMeansNoArguments() {
        ZabbixKeyQuery q = parse("zorka.version");
        assertEquals("zorka.version", q.name());
        assertTrue(q.args().isEmpty());
        assertTrue(parse("zorka.version[ ]").args().isEmpty());
    }

    @Test
    public void testUnquotedArguments() {
        ZabbixKeyQuery q = parse("some_func[1,2,3]");
        assertEquals("some_func", q.name());
        assertEquals(java.util.Arrays.asList("1", "2", "3"), args(q));
        assertFalse(q.args().get(0).quoted());
    }

    @Test
    public void testQuotedArgumentsMayHoldDelimiters() {
        ZabbixKeyQuery q = parse("func3[\"ab[]cd\", \"x,y\"]");
        assertEquals(java.util.Arrays.asList("ab[]cd", "x,y"), args(q));
        assertTrue(q.args().get(0).quoted());
        assertTrue(q.args().get(1).quoted());
    }

    @Test
    public void testWhitespaceAroundTokens() {
        ZabbixKeyQuery q = parse("  zorka__jmx[ \"java\" , java.lang:type=OS ,  Arch ]  ");
        assertEquals("zorka.jmx", q.name());
        assertEquals(java.util.Arrays.asList("java", "java.lang:type=OS", "Arch"), args(q));
    }

    @Test
    public void testEmptyTokens() {
        assertEquals(java.util.Arrays.asList("a", ""), args(parse("fn[a,]")));
        assertEquals(java.util.Arrays.asList("", ""), args(parse("fn[,]")));
        assertEquals(java.util.Arrays.asList(""), args(parse("fn[\"\"]")));
    }

    @Test
    public void testQuoteInsideUnquotedTokenIsRawText() {
        assertEquals(java.util.Arrays.asList("a\"b"), args(parse("fn[a\"b]")));
    }

    @Test
    public void testPrefix() {
        ZabbixKeyQuery q = ZabbixKeyQuery.parse("zabbix.advertise[*]", "test");
        assertEquals("zabbix.advertise", q.name());
        assertTrue(q.args().isEmpty());

        assertEquals("zorka.version", ZabbixKeyQuery.parse("zorka.version[test]", "test").name());
        assertEquals("zorka.version", ZabbixKeyQuery.parse("zorka.version[\"test\"]", "test").name());
        assertNull(ZabbixKeyQuery.parse("zorka.version[test2]", "test"));
        assertNull(ZabbixKeyQuery.parse("zorka.version()", "test"));
        assertNull(ZabbixKeyQuery.parse("zorka.version", "test"));
        assertNull(ZabbixKeyQuery.parse("zorka.version[]", "test"));
    }

    @Test
    public void testPrefixIsDroppedFromArguments() {
        ZabbixKeyQuery q = ZabbixKeyQuery.parse("some_func[test,1,2,3]", "test");
        assertEquals(java.util.Arrays.asList("1", "2", "3"), args(q));

        q = ZabbixKeyQuery.parse("zorka__jmx[\"test\" ,\"java\", \"java.lang:type=OperatingSystem\", \"Arch\"]", "test");
        assertEquals("zorka.jmx", q.name());
        assertEquals(java.util.Arrays.asList("java", "java.lang:type=OperatingSystem", "Arch"), args(q));
    }

    @Test
    public void testSyntaxErrors() {
        assertSyntaxError("fn[\"abc]");       // unterminated quote
        assertSyntaxError("fn[abc");          // missing ]
        assertSyntaxError("fn[abc,");         // missing ]
        assertSyntaxError("fn[\"abc\"x]");    // text after closing quote
        assertSyntaxError("fn[\"abc\" x]");
        assertSyntaxError("fn[abc]x");        // text after ]
        assertSyntaxError("fn[\"abc\"]x");
        assertSyntaxError("fn[a[b]]");        // [ inside unquoted token
        assertSyntaxError("[abc]");           // empty name
        assertSyntaxError("");
        assertSyntaxError("  ");
    }
}
