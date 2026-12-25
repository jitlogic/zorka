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

import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * {@link RecordTemplate} against {@link ObjectInspector#substitute(String, Map)}, its oracle.
 */
public class RecordTemplateUnitTest {

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static final Object THROWING = new Object() {
        @Override
        public String toString() {
            throw new IllegalStateException("hostile");
        }
    };

    private static final Object NULL_STRING = new Object() {
        @Override
        public String toString() {
            return null;
        }
    };

    /** The rendered string, or the class of what was thrown. */
    private static Object outcome(String template, Map<String, Object> record, boolean compiled) {
        try {
            return compiled ? RecordTemplate.of(template).render(record)
                    : ObjectInspector.substitute(template, record);
        } catch (RuntimeException e) {
            return e.getClass();
        }
    }

    private static void same(String template, Map<String, Object> record) {
        assertEquals("template: " + template + " record keys: " + record.keySet(),
                outcome(template, record, false), outcome(template, record, true));
    }

    private static void same(Object expected, String template, Map<String, Object> record) {
        assertEquals("template: " + template, expected, outcome(template, record, true));
        same(template, record);
    }

    @Test
    public void testFieldsAndChains() {
        Map<String, Object> r = rec("E0", "123", "E1", "4567", "R0", "aaa");

        same("123!", "${E0}!", r);
        same("aaa", "${R0}", r);
        same("4", "${E1.length()}", r);
        same("<b>", "<${A.B.C}>", rec("A", ZorkaUtil.map("B", ZorkaUtil.map("C", "b"))));
    }

    @Test
    public void testValuesAreTakenLiterally() {
        for (String v : new String[]{"a $ b", "a.Foo$Bar", "cost $1", "C:\\x", "x\\$b", "x\\", "${A}"}) {
            same(v, "${A}", rec("A", v));
            same("<" + v + ">", "<${A}>", rec("A", v));
        }
    }

    @Test
    public void testDefaults() {
        same("XXX", "${X:XXX}", rec());
        same("ABC", "${X:XXX}", rec("X", "ABC"));
        same("http://h:8080/x", "${X:http://h:8080/x}", rec());
        same("ABC", "${X:http://h:8080/x}", rec("X", "ABC"));
        same("ab", "a${X:}b", rec());
        same("ABC", "${X:}", rec("X", "ABC"));
    }

    @Test
    public void testLimits() {
        same("ABC", "${X~3}", rec("X", "ABCDEF"));
        same("AB", "${X~3}", rec("X", "AB"));
        same("a:b", "${X~3:a:b}", rec());
        same("AB.YY", "${X~2:XX}.${Y~2:YY}", rec("X", "ABCD"));
    }

    @Test
    public void testAlternatives() {
        same("ABC", "${X|Y|Z}", rec("X", "ABC"));
        same("DEF", "${X|Y|Z}", rec("Y", "DEF", "Z", "GHI"));
        same("GHI", "${X|Y|Z}", rec("Z", "GHI"));
        same("JKL", "${X|Y.A|Z}", rec("Y", ZorkaUtil.map("A", "JKL")));
        same("null", "${X|Y}", rec());
    }

    @Test
    public void testSameAsSubstituteForEveryTemplateAndRecord() {
        String[] templates = {
                "", "abc", "$", "{}", "$X", "{X}", "${", "}", "host.name",
                "${X}", "a ${X}", "${X} b", "a ${X} b", "${X}${Y}", "${X}-${Y}-${X}", "${X.length()}", "${X.a.b}",
                "${X..a}", "${.a}", "${X:d}", "${X~2}", "${X~2:defg}", "${:d}", "${X:$1\\}",
                "${}", "${}x}", "${a${b}", "${x", "${|}", "${|X}", "${X|}", "${X~2~3}", "${X~-1}",
                // fallback: left to substitute on every render
                null, "${X~}", "${X~abc}", "${~}", "${.}", "${..}", "${X|.}", "${Y}${X~}",
        };
        Map<?, ?>[] records = {
                rec(), rec("X", "ABCDEF"), rec("X", "", "Y", "$0"), rec("Y", "y"), rec("X", 42, "Y", null),
                rec("X", ZorkaUtil.map("a", ZorkaUtil.map("b", "deep"))), rec("X", THROWING),
                rec("X", NULL_STRING), rec("X", "x", "Y", NULL_STRING), rec("", "empty", "a${b", "odd"),
        };

        for (String template : templates) {
            for (Map<?, ?> record : records) {
                @SuppressWarnings("unchecked")
                Map<String, Object> r = (Map<String, Object>) record;
                same(template, r);
            }
        }
    }

    @Test
    public void testNothingIsKeptBetweenRenders() {
        RecordTemplate t = RecordTemplate.of("<${X:none}>");

        assertEquals("<1>", t.render(rec("X", "1")));
        assertEquals("<2>", t.render(rec("X", "2")));
        assertEquals("<none>", t.render(rec()));
    }

    public static class Ok {
        public int getStatus() {
            return 200;
        }
    }

    public static class Failed {
        private final String status = "500";

        public Object getCause() {
            return new Ok();
        }
    }

    @Test
    public void testOneTemplateOverReceiversOfDifferentClasses() {
        String text = "${RESP.status}/${RESP.cause.status|ALT.status:none}";
        RecordTemplate t = RecordTemplate.of(text);
        Object[][] cases = {
                {rec("RESP", new Ok()), "200/none"},
                {rec("RESP", new Failed()), "500/200"},
                {rec("RESP", ZorkaUtil.map("status", "404"), "ALT", new Failed()), "404/500"},
                {rec("RESP", "text", "ALT", new Ok()), "null/200"},
                {rec(), "null/none"},
        };
        for (int i = 0; i < 50; i++) {
            for (Object[] c : cases) {
                @SuppressWarnings("unchecked")
                Map<String, Object> r = (Map<String, Object>) c[0];
                assertEquals(c[1], t.render(r));
                assertEquals(c[1], ObjectInspector.substitute(text, r));
            }
        }
    }

    @Test
    public void testConstantAndSingleFieldAreNotCopied() {
        String constant = "messaging.system";
        assertSame(constant, RecordTemplate.of(constant).render(rec()));

        String value = "select 1";
        assertSame(value, RecordTemplate.of("${SQL}").render(rec("SQL", value)));
    }

    @Test
    public void testToStringIsTheTemplate() {
        assertEquals("a ${X} b", RecordTemplate.of("a ${X} b").toString());
        assertEquals("${X~}", RecordTemplate.of("${X~}").toString());
        assertNull(RecordTemplate.of(null).toString());
    }
}
