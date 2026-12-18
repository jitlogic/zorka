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

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyArgs;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyQuery;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class ZabbixKeyArgsUnitTest {

    private ZabbixKeyRegistry registry;

    @Before
    public void setUp() {
        registry = new ZabbixKeyRegistry();
        registry.registerCore(new ZabbixKeyTestObjects.Sample());
    }

    private Object[] convert(String request) {
        ZabbixKeyQuery q = ZabbixKeyQuery.parse(request, null);
        return ZabbixKeyArgs.convert(registry.lookup(q.name()), q.args());
    }

    private Object call(String request) throws Exception {
        ZabbixKeyQuery q = ZabbixKeyQuery.parse(request, null);
        return registry.lookup(q.name()).invoke(ZabbixKeyArgs.convert(registry.lookup(q.name()), q.args()));
    }

    private void assertError(String request, String message) {
        try {
            convert(request);
            fail("Expected error '" + message + "' for: " + request);
        } catch (ZabbixKeyException e) {
            assertEquals(message, e.getMessage());
        }
    }

    @Test
    public void testStringAndPrimitives() throws Exception {
        assertEquals("str:abc", call("t.str[abc]"));
        assertEquals("str:a,b", call("t.str[\"a,b\"]"));
        assertEquals("abc/12", call("t.two[abc, 12]"));
        assertEquals("1/2/3.5", call("t.ints[1,2,3.5]"));
        assertEquals("-1/-9999999999/-0.25", call("t.ints[-1,-9999999999,-0.25]"));
        assertEquals("7/8/9.0", call("t.ints[\"7\",\"8\",\"9\"]"));
    }

    @Test
    public void testBoxedTypes() throws Exception {
        assertEquals("1/2/3.5/true", call("t.boxed[1,2,3.5,yes]"));
    }

    @Test
    public void testBooleanForms() throws Exception {
        for (String t : new String[]{"true", "TRUE", "yes", "Yes", "1"}) {
            assertEquals("bool:true", call("t.bool[" + t + "]"));
        }
        for (String f : new String[]{"false", "False", "no", "NO", "0"}) {
            assertEquals("bool:false", call("t.bool[" + f + "]"));
        }
        assertError("t.bool[maybe]", "invalid argument 1: boolean expected");
    }

    @Test
    public void testObjectParameter() throws Exception {
        assertEquals("Integer:42", call("t.obj[42]"));
        assertEquals("Integer:-5", call("t.obj[-5]"));
        assertEquals("Long:3000000000", call("t.obj[3000000000]"));
        assertEquals("Double:3.14", call("t.obj[3.14]"));
        assertEquals("Double:-0.5", call("t.obj[-0.5]"));
        assertEquals("String:abc", call("t.obj[abc]"));
        assertEquals("String:1.2.3", call("t.obj[1.2.3]"));
        assertEquals("String:", call("t.obj[\"\"]"));
        assertEquals("String:99999999999999999999", call("t.obj[99999999999999999999]"));
    }

    @Test
    public void testQuotedDigitsToObjectStayString() throws Exception {
        assertEquals("String:42", call("t.obj[\"42\"]"));
        assertEquals("String:3.14", call("t.obj[\"3.14\"]"));
    }

    @Test
    public void testTrailingStringVarargs() throws Exception {
        assertEquals("a[]", call("t.strs[a]"));
        assertEquals("a[b]", call("t.strs[a,b]"));
        assertEquals("a[b, 1, c d]", call("t.strs[a,b,1,\"c d\"]"));
        Object[] args = convert("t.strs[a,b,c]");
        assertEquals(2, args.length);
        assertTrue(args[1] instanceof String[]);
    }

    @Test
    public void testTrailingObjectVarargs() throws Exception {
        assertEquals("", call("t.objs"));
        assertEquals("Integer:1 String:x Double:2.5 String:3", call("t.objs[1,x,2.5,\"3\"]"));
        Object[] args = convert("t.objs[1,2]");
        assertEquals(1, args.length);
        assertTrue(args[0] instanceof Object[]);
        assertEquals(0, ((Object[]) convert("t.objs[]")[0]).length);
    }

    @Test
    public void testWrongNumberOfArguments() {
        assertError("t.none[1]", "wrong number of arguments");
        assertError("t.two[a]", "wrong number of arguments");
        assertError("t.two[a,1,2]", "wrong number of arguments");
        assertError("t.strs", "wrong number of arguments");
    }

    @Test
    public void testInvalidArgument() {
        assertError("t.two[a,b]", "invalid argument 2: int expected");
        assertError("t.ints[1,x,2]", "invalid argument 2: long expected");
        assertError("t.ints[1,2,x]", "invalid argument 3: double expected");
        assertError("t.ints[1.5,2,3]", "invalid argument 1: int expected");
        assertError("t.boxed[1,2,3,x]", "invalid argument 4: Boolean expected");
        assertError("t.boxed[x,2,3,true]", "invalid argument 1: Integer expected");
    }
}
