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

import com.jitlogic.zorka.api.TraceTypes;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** The 14 Trace Types of the Module API. */
public class TraceTypesUnitTest {

    private static final List<String> EXPECTED = Arrays.asList("http", "db", "messaging", "rpc", "graphql",
        "websocket", "job", "async", "integration", "mail", "startup", "spring", "breaker", "app");

    @Test
    public void testAllListsFourteenTypesInSpecOrder() {
        assertEquals(EXPECTED, TraceTypes.ALL);
    }

    @Test
    public void testAllIsUnmodifiable() {
        try {
            TraceTypes.ALL.add("camel");
            fail("ALL should be unmodifiable");
        } catch (UnsupportedOperationException e) {
            // expected
        }
        try {
            TraceTypes.ALL.remove(0);
            fail("ALL should be unmodifiable");
        } catch (UnsupportedOperationException e) {
            // expected
        }
    }

    @Test
    public void testEveryStringConstantEqualsItsLowerCasedName() throws Exception {
        List<String> values = new ArrayList<String>();
        for (Field f : TraceTypes.class.getDeclaredFields()) {
            if (f.getType() != String.class) {
                continue;
            }
            int m = f.getModifiers();
            assertTrue(f.getName(), Modifier.isPublic(m) && Modifier.isStatic(m) && Modifier.isFinal(m));
            assertEquals(f.getName().toLowerCase(), f.get(null));
            values.add((String) f.get(null));
        }
        assertEquals("exactly 14 String constants", 14, values.size());
        assertEquals(EXPECTED, TraceTypes.ALL);
        assertTrue(values.containsAll(EXPECTED));
    }

    @Test
    public void testConstantsHaveSpecValues() {
        assertEquals("http", TraceTypes.HTTP);
        assertEquals("db", TraceTypes.DB);
        assertEquals("messaging", TraceTypes.MESSAGING);
        assertEquals("rpc", TraceTypes.RPC);
        assertEquals("graphql", TraceTypes.GRAPHQL);
        assertEquals("websocket", TraceTypes.WEBSOCKET);
        assertEquals("job", TraceTypes.JOB);
        assertEquals("async", TraceTypes.ASYNC);
        assertEquals("integration", TraceTypes.INTEGRATION);
        assertEquals("mail", TraceTypes.MAIL);
        assertEquals("startup", TraceTypes.STARTUP);
        assertEquals("spring", TraceTypes.SPRING);
        assertEquals("breaker", TraceTypes.BREAKER);
        assertEquals("app", TraceTypes.APP);
    }
}
