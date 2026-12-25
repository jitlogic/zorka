package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** One {@code ${...}}: the same value as the text formatter gives, with its type kept. */
public class OperandUnitTest {

    public enum Status { PAID }

    public static class Customer {
        private final String secret = "hidden";

        public String getName() {
            return "Ann";
        }
    }

    public static class Base {
        private final int inherited = 7;
    }

    public static class Order extends Base {
        private final long total = 1200L;

        public Customer getCustomer() {
            return new Customer();
        }

        public boolean isPaid() {
            return true;
        }

        /** As a record accessor. */
        public String reference() {
            return "R-1";
        }

        public Status getStatus() {
            return Status.PAID;
        }

        public String getBroken() {
            throw new IllegalStateException("broken");
        }
    }

    private static final Set<String> KNOWN = new HashSet<String>(Arrays.asList("arg", "arg1", "order", "self"));

    private static final String KNOWN_SUFFIX = " (known: arg, arg1, order, self)";

    private final List<String> warnings = new ArrayList<String>();
    private final Dyn dyn = new DynImpl(warnings::add);

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> fullRecord() {
        List<Object> items = new ArrayList<Object>(Arrays.<Object>asList("apple", "pear"));
        return rec("order", new Order(), "arg", rec("items", items, "array", new String[]{"a", "b"},
                "ints", new int[]{4, 5, 6}, "headers", rec("host", "h1", "size", "XL")),
            "arg1", "a long comment");
    }

    private Object value(String template, Map<String, Object> record) {
        return Operand.parse(template, 0, KNOWN).bind(dyn).value(record);
    }

    @Test
    public void sameAsTheTextFormatter() {
        String[] templates = {
            // getters, is-getters, record accessors, private and inherited fields
            "${order.customer.name}", "${order.paid}", "${order.reference}", "${order.total}", "${order.inherited}",
            "${order.customer.secret}", "${order.status}", "${order.status.name()}",
            // maps, lists, arrays, size() and length
            "${arg.headers.host}", "${arg.headers.size}", "${arg.headers.size()}", "${arg.items.0}",
            "${arg.items.1.length()}", "${arg.items.size()}", "${arg.items.size}", "${arg.items.7}",
            "${arg.array.1}", "${arg.array.length}", "${arg.ints.2}", "${arg.ints.length}", "${arg.ints.x}",
            // missing values and defaults
            "${arg.nothing}", "${arg.nothing:none}", "${arg.nothing:}", "${arg.nothing:a|b~1:c}",
            "${order.broken:fallback}", "${order.customer.nothing.more:5}", "${self:x y}", "${self:-2}",
            // alternatives
            "${self|arg1}", "${order.nothing|order.customer.name}", "${arg1|order}", "${self|order.nothing:none}",
            "${self|arg1|}",
            // limits, trailing separators
            "${arg1~6}", "${arg1~100}", "${self~3:default}", "${order.customer.name~2~9:none}",
            "${arg1.}", "${arg1|}", "${arg.items.0|arg1~2:x}",
        };
        for (Map<String, Object> record : Arrays.asList(fullRecord(), rec(), rec("self", "me"))) {
            for (String t : templates) {
                assertEquals(t + " on " + record.keySet(), RecordTemplate.of(t).render(record),
                    String.valueOf(value(t, record)));
            }
        }
    }

    @Test
    public void valuesKeepTheirType() {
        Map<String, Object> r = fullRecord();
        assertEquals(Long.valueOf(1200), value("${order.total}", r));
        assertEquals(Integer.valueOf(7), value("${order.inherited}", r));
        assertEquals(Boolean.TRUE, value("${order.paid}", r));
        assertEquals(Status.PAID, value("${order.status}", r));
        assertEquals(Integer.valueOf(2), value("${arg.items.size()}", r));
        assertEquals(null, value("${arg.nothing}", r));
        assertSame(r.get("order"), value("${self|order}", r));
    }

    @Test
    public void defaultIsATextOrANumberWhenItLooksLikeOne() {
        Map<String, Object> r = rec();
        assertEquals("none", value("${self:none}", r));
        assertEquals("", value("${self:}", r));
        assertEquals("true", value("${self:true}", r));
        assertEquals(Long.valueOf(5), value("${self:5}", r));
        assertEquals(Long.valueOf(-5), value("${self:-5}", r));
        assertEquals(Double.valueOf(2.5), value("${self:2.5}", r));
        assertEquals(Double.valueOf(1000), value("${self:1e3}", r));
        assertEquals(Double.valueOf(1e19), value("${self:10000000000000000000}", r));
        for (String text : new String[]{"+5", "1.", ".5", " 5", "5 ", "0x10", "5L", "NaN", "Infinity", "-"}) {
            assertEquals(text, value("${self:" + text + "}", r));
        }
    }

    @Test
    public void limitCutsTextsOnly() {
        Map<String, Object> r = rec("arg", 123456, "arg1", new StringBuilder("abcdef"));
        assertEquals(Integer.valueOf(123456), value("${arg~2}", r));
        assertEquals("ab", value("${arg1~2}", r));
        assertSame(r.get("arg1"), value("${arg1~20}", r));
        assertEquals("de", value("${self~2:default}", r));
        assertEquals(Long.valueOf(12), value("${self~2:12345}", r));
        assertEquals("", value("${arg1~0}", r));
        // a missing value stays missing: only the formatter has a text "null" to cut
        assertEquals(null, value("${self~2}", r));
    }

    /** Any text can be a map key, so none of these is a mistake. */
    @Test
    public void calculationOrCallWithParametersIsAStepThatHasNoValue() {
        Map<String, Object> r = fullRecord();
        for (String t : new String[]{"${order.total>1000}", "${order.total*2}", "${order.reference.substring(1)}"}) {
            assertEquals(t, null, value(t, r));
        }
        assertEquals("v", value("${arg.a>1}", rec("arg", rec("a>1", "v"))));
        assertEquals(new ArrayList<String>(), warnings);
    }

    private static void rejected(String template, String message) {
        try {
            Operand.parse(template, template.indexOf("${"), KNOWN);
            fail("accepted: " + template);
        } catch (IllegalArgumentException e) {
            assertEquals(message + " in \"" + template + "\"", e.getMessage().replace(KNOWN_SUFFIX, ""));
        }
    }

    @Test
    public void unknownNamesAreRejectedWithTheKnownOnes() {
        try {
            Operand.parse("${ordr.status}", 0, KNOWN);
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("unknown name 'ordr' at 3 in \"${ordr.status}\" (known: arg, arg1, order, self)",
                e.getMessage());
        }
        rejected("${ self }", "unknown name ' self ' at 3");
        rejected("x ${self|ordr}", "unknown name 'ordr' at 10");
        rejected("${ordr|self}", "unknown name 'ordr' at 3");
        rejected("${self ~3}", "unknown name 'self ' at 3");
        rejected("${a${b}", "unknown name 'a${b' at 3");
    }

    @Test
    public void malformedOperandsAreRejectedAtTheOffendingCharacter() {
        rejected("${}", "missing name at 3");
        rejected("${:none}", "missing name at 3");
        rejected("${|}", "missing name at 3");
        rejected("${.}", "missing name at 3");
        rejected("${.self}", "missing name at 3");
        rejected("${|self}", "missing name at 3");
        rejected("${self||arg}", "missing name at 8");
        rejected("ab ${self", "unclosed ${ at 4");
        rejected("${self.a b}", "space inside ${ } at 9");
        rejected("${self. a}", "space inside ${ } at 8");
        rejected("${self|arg\t:x}", "unknown name 'arg\t' at 8");
        rejected("${self~ 3}", "space inside ${ } at 8");
        rejected("${self..a}", "empty step at 8");
        rejected("${self|arg.a..b}", "empty step at 14");
        rejected("${self~abc}", "'~' needs a length of 0 or more, not 'abc' at 8");
        rejected("${self~-1}", "'~' needs a length of 0 or more, not '-1' at 8");
        rejected("${self~}", "'~' needs a length of 0 or more, not '' at 8");
        rejected("${self~:x}", "'~' needs a length of 0 or more, not '' at 8");
        rejected("${self~99999999999}", "'~' needs a length of 0 or more, not '99999999999' at 8");
    }

    @Test
    public void whatTheFormatterIgnoresIsAccepted() {
        Map<String, Object> r = rec("self", "abcdef");
        for (String t : new String[]{"${self.}", "${self|}", "${self~2~9}", "${self~2~}", "${self: a b }", "${self:~x|.}"}) {
            assertEquals(t, RecordTemplate.of(t).render(r), String.valueOf(value(t, r)));
        }
    }
}
