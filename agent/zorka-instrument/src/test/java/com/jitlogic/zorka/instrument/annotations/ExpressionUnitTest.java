package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Conditions and numbers ({@code when}, {@code @Counter.add}, {@code @Gauge.sample}), as the reference says. */
public class ExpressionUnitTest {

    public enum Status {
        PAID,
        OPEN {
            @Override
            public String toString() {
                return "still open";
            }
        }
    }

    private static final Set<String> KNOWN = new HashSet<String>(
        Arrays.asList("x", "y", "z", "t", "f", "s", "e", "self", "arg1", "result", "error", "time"));

    private final List<String> warnings = new ArrayList<String>();
    private final Dyn dyn = new DynImpl(warnings::add);

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /** x = 5, y = 2, z = 0, t = true, f = false, s = "abc", e = PAID; "self" is missing. */
    private static final Map<String, Object> RECORD =
        rec("x", 5, "y", 2L, "z", 0, "t", true, "f", false, "s", "abc", "e", Status.PAID);

    private Expression parse(String text) {
        return Expression.parse(text, KNOWN, dyn);
    }

    private void conditions(boolean expected, String... texts) {
        for (String text : texts) {
            assertEquals(text, expected, parse(text).test(RECORD));
        }
    }

    /** Paths are looked up when the expression is made; a call only reads them. */
    @Test
    public void pathsAreBoundOnce() {
        List<String> used = new ArrayList<String>();
        Dyn recording = (Dyn) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Dyn.class},
            (proxy, method, args) -> {
                used.add(method.getName());
                return method.invoke(dyn, args);
            });
        Expression e = Expression.parse("${s.length()} == 3 && ${self.none|e.name()} == 'PAID' && ${t}", KNOWN, recording);
        assertEquals(Arrays.asList("pathView", "pathView", "pathView"), used);
        for (int i = 0; i < 3; i++) {
            assertTrue(e.test(RECORD));
        }
        assertEquals(3, used.size());
    }

    // ---- comparisons and literals -----------------------------------------------------------------------------

    @Test
    public void comparisonOperators() {
        conditions(true, "${y} < ${x}", "${y} <= 2", "${x} > 4.5", "${x} >= 5", "1 < 1.5", "1e1 > 9",
            "${x} == 5", "${x} == 5.0", "${x} != 6", "true == ${t}", "false != ${t}", "${s} == 'abc'", "${s} != 'abd'");
        conditions(false, "${x} < ${y}", "${y} <= 1", "${x} > 5", "${x} >= 6", "${x} == 6", "${x} != 5",
            "${f} == true", "${s} == 'ABC'", "${s} != 'abc'");
    }

    @Test
    public void singleAndDoubleQuotes() {
        conditions(true, "${s} == \"abc\"", "'abc' == \"abc\"", "\"it's\" == \"it's\"", "'say \"hi\"' != 'say hi'",
            "'${s}' != ${s}", "'a\\b' == \"a\\b\"", "'' == \"\"", "'} && (' == '} && ('");
    }

    @Test
    public void onlyBooleanTrueIsATrueCondition() {
        conditions(true, "true", "${t}", " ( ( true ) ) ");
        conditions(false, "false", "${f}", "1", "'true'", "${s}", "${x}", "null", "${self}", "${self:true}");
    }

    @Test
    public void textsAreComparedByContent() {
        Map<String, Object> r = rec("s", new StringBuilder("abc"), "x", 'a', "y", new String("abc"));
        for (String text : new String[]{"${s} == 'abc'", "${s} == ${y}", "${x} == 'a'", "${x} != 'b'"}) {
            assertEquals(text, true, parse(text).test(r));
        }
    }

    @Test
    public void enumConstantEqualsTheTextOfItsName() {
        conditions(true, "${e} == 'PAID'", "'PAID' == ${e}", "${e} != 'OPEN'", "${e} == ${e}", "${e.name()} == 'PAID'");
        conditions(false, "${e} == 'paid'", "${e} != 'PAID'");
        Map<String, Object> r = rec("e", Status.OPEN, "x", Status.PAID);
        assertEquals(true, parse("${e} == 'OPEN'").test(r));
        assertEquals(false, parse("${e} == 'still open'").test(r));
        assertEquals(false, parse("${e} == ${x}").test(r));
    }

    @Test
    public void missingValues() {
        conditions(true, "${self} == null", "null == ${self}", "${x} != null", "null != ${x}", "null == null",
            "${self} == (null)");
        conditions(false, "${self} != null", "null != ${self}", "${x} == null", "null != null",
            "${self} == 1", "${self} != 1", "${self} != 'a'", "${self} == ${self}", "${self} != ${self}",
            "${self} < 1", "${self} <= 1", "${self} > 1", "${self} >= 1", "null < 1", "1 >= null");
    }

    @Test
    public void defaultIsATextOrANumber() {
        conditions(true, "${self:5} == 5", "${self:5} > 4", "${self:-1.5} < 0", "${self:none} == 'none'",
            "${self:true} == 'true'", "${self:} == ''", "${self|x:9} == 5");
        conditions(false, "${self:true} == true", "${self:5} == '5'");
    }

    @Test
    public void everythingOfTheTextFormWorksInAnOperand() {
        conditions(true, "${s.length()} == 3", "${s~2} == 'ab'", "${self|s~1} == 'a'", "${self|y} == 2",
            "${self|z.nothing:none} == 'none'", "${x~1} == 5");
    }

    @Test
    public void namesUsedAlternativesIncluded() {
        assertEquals(new HashSet<String>(Arrays.asList("x", "y", "self", "time")),
            parse("${x.a.b} > 0 && ${self|y:1} == 'a${z}' || ${time} > 5").names());
        assertEquals(new HashSet<String>(), parse("1").names());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void namesCannotBeChanged() {
        parse("${x}").names().add("y");
    }

    // ---- logic, arithmetic and precedence ----------------------------------------------------------------------

    private void numbers(Object expected, String... texts) {
        for (String text : texts) {
            assertEquals(text, expected, parse(text).number(RECORD));
        }
    }

    @Test
    public void logicalOperators() {
        conditions(true, "${t} && true", "${f} || ${t}", "!${f}", "!false", "!!${t}", "${t} && !${f} && 1 < 2",
            "false || false || true");
        conditions(false, "${t} && ${f}", "${f} || false", "!${t}", "!!${f}", "${t} && 1", "1 || 0", "!1", "!'false'",
            "!null");
    }

    @Test
    public void notOfAMissingValueIsFalse() {
        conditions(false, "!${self}", "${self} || false", "${self} && true");
        conditions(true, "!(${self} > 5)", "!(${self} == 1)", "${self} || true");
    }

    @Test
    public void arithmeticOperators() {
        numbers(7L, "${x} + ${y}", "10 - 3", "${x} + 1 + 1");
        numbers(3L, "${x} - ${y}");
        numbers(10L, "${x} * ${y}");
        numbers(2L, "${x} / ${y}");
        numbers(1L, "${x} % ${y}");
        numbers(-5L, "-${x}", "- ${x}", "0 - ${x}");
        numbers(5L, "- -${x}", "--5");
        numbers(-2.5, "-2.5");
        numbers(5L, "10 - 3 - 2");
        numbers(1L, "8 / 4 / 2");
        numbers(1L, "17 % 7 % 2");
    }

    @Test
    public void precedenceOfNeighbouringLevels() {
        // sign over * / %: the other grouping would negate the product, a number, not a missing one
        conditions(true, "!${x} * 2 == null");
        // * / % over + -
        numbers(14L, "2 + 3 * 4", "3 * 4 + 2");
        numbers(7L, "10 - 7 % 4", "10 - 9 / 3");
        // + - over < <= > >=
        conditions(true, "1 + 1 < 3", "3 > 1 + 1", "2 <= 1 + 1", "1 + 1 >= 2");
        // < <= > >= over == !=
        conditions(true, "1 < 2 == true", "false == 2 < 1", "true != 2 <= 1");
        // == != over &&
        conditions(true, "true && 1 == 1", "1 != 2 && true");
        conditions(false, "false && false == false");
        // && over ||
        conditions(true, "true || false && false", "false && false || true");
    }

    @Test
    public void parentheses() {
        numbers(20L, "(2 + 3) * 4");
        numbers(-3L, "-(1 + 2)");
        numbers(9L, "10 - (3 - 2)");
        conditions(false, "(true || false) && false", "!(1 < 2)");
        conditions(true, "(false && false) == false", "((${x} + 1) * (${y})) == 12");
    }

    // ---- the reference's rules of values ------------------------------------------------------------------------

    @Test
    public void wholeNumbersAreLongOthersDouble() {
        Object[] wholes = {(byte) 7, (short) 7, 7, 7L, new AtomicInteger(7), new AtomicLong(7), adder(7),
            BigInteger.valueOf(7)};
        for (Object whole : wholes) {
            assertEquals(whole.getClass().getName(), 3L, parse("${x} / 2").number(rec("x", whole)));
        }
        Object[] others = {7f, 7d, new BigDecimal("7")};
        for (Object other : others) {
            assertEquals(other.getClass().getName(), 3.5, parse("${x} / 2").number(rec("x", other)));
        }
        numbers(2L, "5 / 2");
        numbers(2.5, "5.0 / 2", "5 / 2.0", "5e0 / 2");
        numbers(1.5, "5.5 % 2", "0.5 + 1", "3 - 1.5", "0.75 * 2");
        assertEquals(Double.valueOf(1.8446744073709552E19),
            parse("${x}").number(rec("x", BigInteger.ONE.shiftLeft(64))));
        numbers(1e19, "10000000000000000000");
        // long arithmetic wraps as in Java
        numbers(Long.MIN_VALUE, "9223372036854775807 + 1");
        assertEquals(Long.valueOf(Long.MIN_VALUE), parse("${x} / -1").number(rec("x", Long.MIN_VALUE)));
        // a long and a double are compared as double
        conditions(true, "9223372036854775807 == 9223372036854775807.0", "1 == 1.0");
        conditions(false, "9223372036854775807 == 9223372036854775806");
    }

    private static LongAdder adder(long value) {
        LongAdder adder = new LongAdder();
        adder.add(value);
        return adder;
    }

    @Test
    public void plusOnlyAddsNumbers() {
        numbers(null, "'a' + 'b'", "${s} + 1", "1 + ${s}", "${s:5} + '1'", "true + 1", "${self} + 1", "null + 1");
        numbers(6L, "${self:5} + 1");
    }

    @Test
    public void dividingByZeroGivesAMissingValue() {
        numbers(null, "1 / 0", "1 % 0", "1.5 / 0", "1 / 0.0", "1 % -0.0", "${x} / ${z}", "1 + 1 / 0", "-(1 / 0)");
        conditions(true, "1 / 0 == null");
        conditions(false, "1 / 0 > 0", "1 / 0 == 1 / 0");
    }

    @Test
    public void operandsOfTheWrongType() {
        numbers(null, "${s} - 1", "${t} * 2", "2 / ${e}", "'4' % 2", "-${s}", "-null");
        conditions(false, "${s} < 'b'", "'a' <= 'b'", "${s} > 1", "${t} >= 0", "${e} < ${e}", "'1' == 1", "${t} == 'true'",
            "${x} == '5'");
        conditions(true, "'1' != 1", "${t} != 'true'", "${x} != ${s}", "${e} != ${t}");
    }

    @Test
    public void otherObjectsAreComparedByEquals() {
        Map<String, Object> r = rec("x", Arrays.asList(1, 2), "y", Arrays.asList(1, 2), "z", Arrays.asList(2));
        assertEquals(true, parse("${x} == ${y}").test(r));
        assertEquals(false, parse("${x} == ${z}").test(r));
        assertEquals(true, parse("${x} != ${z}").test(r));
    }

    // ---- numbers ------------------------------------------------------------------------------------------------

    @Test
    public void numberGivesAFiniteLongOrDoubleOrNothing() {
        numbers(1L, "1");
        numbers(500L, "${x} * 100");
        numbers(5L, "${result:5}");
        numbers(null, "${self}", "null", "true", "'5'", "${s}", "${e}", "1 < 2", "1e999", "1e308 * 10");
        assertEquals(null, parse("${x}").number(rec("x", Double.NaN)));
        assertEquals(null, parse("${x}").number(rec("x", Float.NEGATIVE_INFINITY)));
        assertEquals(Double.valueOf(12.5), parse("${result}").number(rec("result", new BigDecimal("12.5"))));
    }

    // ---- syntax errors ------------------------------------------------------------------------------------------

    private String error(String text) {
        try {
            parse(text);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        throw new AssertionError("accepted: " + text);
    }

    private void rejected(String text, String problem) {
        assertEquals(problem + " in \"" + text + "\"", error(text));
    }

    @Test
    public void syntaxErrorsAreRejectedWithProblemAndColumn() {
        rejected("", "missing operand at 1");
        rejected("  ", "missing operand at 3");
        rejected("${x} +", "missing operand at 7");
        rejected("!", "missing operand at 2");
        rejected("${x} && || true", "unexpected '|' at 9");
        rejected("1 + * 2", "unexpected '*' at 5");
        rejected(".5", "unexpected '.' at 1");
        rejected("1.", "unexpected '.' at 2");
        rejected("1.5.2", "unexpected '.' at 4");
        rejected("1e", "unexpected 'e' at 2");
        rejected("(${x} > 1", "missing ')' at 10");
        rejected("${x})", "unexpected ')' at 5");
        rejected("()", "unexpected ')' at 2");
        rejected("${x} = 1", "unexpected '=' at 6");
        rejected("${x} & true", "unexpected '&' at 6");
        rejected("${x} ${y}", "unexpected '$' at 6");
        rejected("$x", "unexpected '$' at 1");
        rejected("x == 'PAID'", "unknown word 'x' at 1");
        rejected("${x} == TRUE", "unknown word 'TRUE' at 9");
        rejected("nullx", "unknown word 'nullx' at 1");
        rejected("${x} == 'a", "unclosed quote at 9");
        rejected("1 + ${x", "unclosed ${ at 5");
        rejected("${x} ? 1 : 2", "unexpected '?' at 6");
        rejected("${x.equals(1)} + ${x~abc}", "'~' needs a length of 0 or more, not 'abc' at 22");
        rejected("1 > ${ x }", "unknown name ' x ' at 7", true);
    }

    private void rejected(String text, String problem, boolean knownListed) {
        assertEquals(problem + " in \"" + text + "\" (known: arg1, e, error, f, result, s, self, t, time, x, y, z)",
            error(text));
    }

    @Test
    public void unknownNameIsReportedWithTheKnownOnes() {
        try {
            Expression.parse("${ordr.status} == 'PAID'", new HashSet<String>(Arrays.asList("self", "order", "arg1")), dyn);
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("unknown name 'ordr' at 3 in \"${ordr.status} == 'PAID'\" (known: arg1, order, self)",
                e.getMessage());
        }
    }

    @Test
    public void veryDeepNestingIsRejected() {
        for (String opening : new String[]{"(", "!", "-"}) {
            String message = error(repeat(opening, 100000) + "1");
            assertTrue(message.substring(0, 40), message.startsWith("nested too deeply at "));
        }
    }

    private static String repeat(String s, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    // ---- failures and threads -----------------------------------------------------------------------------------

    public static class Hostile {
        public String getName() {
            throw new IllegalStateException("getter");
        }

        @Override
        public boolean equals(Object o) {
            throw new AssertionError("equals");
        }

        @Override
        public int hashCode() {
            return 0;
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }
    }

    private static final class HostileNumber extends Number {
        @Override
        public int intValue() {
            throw new IllegalStateException("number");
        }

        @Override
        public long longValue() {
            throw new IllegalStateException("number");
        }

        @Override
        public float floatValue() {
            throw new IllegalStateException("number");
        }

        @Override
        public double doubleValue() {
            throw new IllegalStateException("number");
        }
    }

    private static final class HostileText implements CharSequence {
        @Override
        public int length() {
            throw new IllegalStateException("length");
        }

        @Override
        public char charAt(int index) {
            throw new IllegalStateException("charAt");
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw new IllegalStateException("subSequence");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }
    }

    @Test
    public void aThrowingGetterGivesAMissingValue() {
        Map<String, Object> r = rec("x", new Hostile());
        assertEquals(true, parse("${x.name} == null").test(r));
        assertEquals(false, parse("${x.name} == 'a'").test(r));
        assertEquals(Long.valueOf(3), parse("${x.name:3}").number(r));
    }

    @Test
    public void whatCannotBeEvaluatedIsFalseAndNoNumber() {
        Object[][] cases = {
            {"${x} == 'a'", new Hostile()}, {"${x} != 1", new Hostile()}, {"${x} == ${x}", new Hostile()},
            {"${x} + 1", new HostileNumber()}, {"${x} == null", new HostileNumber()},
            {"${x} == 'a'", new HostileText()}, {"${x~1} == 'a'", new HostileText()},
        };
        for (Object[] c : cases) {
            Expression expression = parse((String) c[0]);
            assertEquals((String) c[0], false, expression.test(rec("x", c[1])));
            assertNull((String) c[0], expression.number(rec("x", c[1])));
        }
        String longSum = "1" + repeat(" + 1", 100000);
        assertNull(parse(longSum).number(rec()));
        assertEquals(false, parse(longSum + " > 0").test(rec()));
    }

    @Test
    public void noOperatorThrowsOnAnyOperands() {
        String[] operators = {"+", "-", "*", "/", "%", "<", "<=", ">", ">=", "==", "!=", "&&", "||"};
        Object[] values = {null, 0, 1.5, Double.NaN, Long.MIN_VALUE, -1, true, "a", 'c', Status.PAID, new Object(),
            new int[0], new Hostile(), new HostileNumber(), new HostileText()};
        for (String operator : operators) {
            Expression binary = parse("${x} " + operator + " ${y}");
            for (Object a : values) {
                for (Object b : values) {
                    binary.test(rec("x", a, "y", b));
                    binary.number(rec("x", a, "y", b));
                }
            }
        }
        for (Object a : values) {
            for (String unary : new String[]{"!${x}", "-${x}"}) {
                parse(unary).test(rec("x", a));
                parse(unary).number(rec("x", a));
            }
        }
    }

    @Test
    public void oneInstanceServesManyThreads() throws Exception {
        final Expression number = parse("${x} * 2 + ${y}");
        final Expression condition = parse("${s|x} == ${y} && ${x} >= 0");
        final AtomicInteger wrong = new AtomicInteger();
        Thread[] threads = new Thread[4];
        for (int i = 0; i < threads.length; i++) {
            final int seed = i * 100000;
            threads[i] = new Thread(() -> {
                for (int k = seed; k < seed + 5000; k++) {
                    Map<String, Object> r = rec("x", k, "y", k);
                    if (number.number(r).longValue() != 3L * k || !condition.test(r)) {
                        wrong.incrementAndGet();
                    }
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertEquals(0, wrong.get());
    }
}
