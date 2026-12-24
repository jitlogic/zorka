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
package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.Dyn;

import java.math.BigInteger;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Matcher;

/**
 * A condition or number of an annotation ({@code when}, {@code @Counter.add}, {@code @Gauge.sample}), parsed once
 * when the class is loaded and evaluated on the record of a call. Operators, values, missing values and failures are
 * those of the annotation reference, § Expressions. Immutable and thread-safe; no scripting, no class loading.
 */
final class Expression {

    private final Node root;
    private final Set<String> names;
    private final Dyn dyn;

    private Expression(Node root, Set<String> names, Dyn dyn) {
        this.root = root;
        this.names = names;
        this.dyn = dyn;
    }

    /**
     * @param knownNames names an operand may begin with
     * @throws IllegalArgumentException with a message for the warning
     */
    static Expression parse(String text, Set<String> knownNames, Dyn dyn) {
        Parser parser = new Parser(text, knownNames);
        Node root;
        try {
            root = parser.parse();
        } catch (StackOverflowError e) {
            throw parser.error("nested too deeply");
        }
        return new Expression(root, Collections.unmodifiableSet(parser.names), dyn);
    }

    /**
     * Checks a text template ({@code expr}, {@code @Trace.value}, {@code @Failure.type}) and returns the names it uses.
     *
     * @throws IllegalArgumentException with a message for the warning
     */
    static Set<String> templateNames(String template, Set<String> knownNames) {
        Set<String> names = new HashSet<String>();
        for (int at = template.indexOf("${"); at >= 0; ) {
            Operand operand = Operand.parse(template, at, knownNames);
            operand.addNamesTo(names);
            at = template.indexOf("${", operand.end());
        }
        return Collections.unmodifiableSet(names);
    }

    /** The names the operands begin with, alternatives included. */
    Set<String> names() {
        return names;
    }

    /** True only when the value is Boolean TRUE; never throws. */
    boolean test(Map<String, Object> record) {
        return Boolean.TRUE.equals(evaluate(record));
    }

    /** A finite Long or Double, or null; never throws. */
    Number number(Map<String, Object> record) {
        Object value = evaluate(record);
        if (value instanceof Long) {
            return (Long) value;
        }
        if (value instanceof Double) {
            double d = (Double) value;
            return Double.isNaN(d) || Double.isInfinite(d) ? null : (Double) value;
        }
        return null;
    }

    /** The value on a record; null when it is missing or cannot be had. */
    private Object evaluate(Map<String, Object> record) {
        try {
            return root.eval(record, dyn);
        } catch (Throwable e) {
            // application code runs here: toString, equals, Number and CharSequence methods
            return null;
        }
    }

    // ---- parser ------------------------------------------------------------------------------------------------

    /** Recursive descent, one method per precedence level. */
    private static final class Parser {

        private final String text;
        private final Set<String> knownNames;
        private final Set<String> names = new HashSet<String>();

        /** Index of the next character. */
        private int at;

        Parser(String text, Set<String> knownNames) {
            this.text = text;
            this.knownNames = knownNames;
        }

        Node parse() {
            Node node = or();
            skipSpaces();
            if (at < text.length()) {
                throw error("unexpected '" + text.charAt(at) + "'");
            }
            return node;
        }

        private Node or() {
            Node node = and();
            while (eat("||")) {
                node = new Logical(node, and(), true);
            }
            return node;
        }

        private Node and() {
            Node node = equality();
            while (eat("&&")) {
                node = new Logical(node, equality(), false);
            }
            return node;
        }

        private Node equality() {
            Node node = relational();
            while (true) {
                if (eat("==")) {
                    node = new Equality(node, relational(), true);
                } else if (eat("!=")) {
                    node = new Equality(node, relational(), false);
                } else {
                    return node;
                }
            }
        }

        private Node relational() {
            Node node = additive();
            while (true) {
                if (eat("<=")) {
                    node = new Order(node, additive(), true, true, false);
                } else if (eat(">=")) {
                    node = new Order(node, additive(), false, true, true);
                } else if (eat("<")) {
                    node = new Order(node, additive(), true, false, false);
                } else if (eat(">")) {
                    node = new Order(node, additive(), false, false, true);
                } else {
                    return node;
                }
            }
        }

        private Node additive() {
            Node node = multiplicative();
            while (true) {
                if (eat("+")) {
                    node = new Arithmetic(node, multiplicative(), '+');
                } else if (eat("-")) {
                    node = new Arithmetic(node, multiplicative(), '-');
                } else {
                    return node;
                }
            }
        }

        private Node multiplicative() {
            Node node = unary();
            while (true) {
                if (eat("*")) {
                    node = new Arithmetic(node, unary(), '*');
                } else if (eat("/")) {
                    node = new Arithmetic(node, unary(), '/');
                } else if (eat("%")) {
                    node = new Arithmetic(node, unary(), '%');
                } else {
                    return node;
                }
            }
        }

        private Node unary() {
            if (eat("!")) {
                return new Not(unary());
            }
            if (eat("-")) {
                return new Negation(unary());
            }
            return primary();
        }

        private Node primary() {
            skipSpaces();
            if (text.startsWith("${", at)) {
                Operand operand = Operand.parse(text, at, knownNames);
                operand.addNamesTo(names);
                at = operand.end();
                return new Value(operand);
            }
            if (eat("(")) {
                Node node = or();
                if (!eat(")")) {
                    throw error("missing ')'");
                }
                return node;
            }
            char c = at < text.length() ? text.charAt(at) : 0;
            if (c == '\'' || c == '"') {
                int close = text.indexOf(c, at + 1);
                if (close < 0) {
                    throw error("unclosed quote");
                }
                String literal = text.substring(at + 1, close);
                at = close + 1;
                return new Literal(literal);
            }
            Matcher number = Operand.LITERAL.matcher(text).region(at, text.length());
            if (number.lookingAt()) {
                at = number.end();
                return new Literal(Operand.number(number.group()));
            }
            return word();
        }

        private Node word() {
            int end = at;
            while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                end++;
            }
            String word = text.substring(at, end);
            if (word.equals("null")) {
                at = end;
                return Literal.NULL;
            }
            if (word.equals("true") || word.equals("false")) {
                at = end;
                return new Literal(Boolean.valueOf(word));
            }
            if (!word.isEmpty()) {
                throw error("unknown word '" + word + "'");
            }
            throw error(at < text.length() ? "unexpected '" + text.charAt(at) + "'" : "missing operand");
        }

        private boolean eat(String token) {
            skipSpaces();
            if (!text.startsWith(token, at)) {
                return false;
            }
            at += token.length();
            return true;
        }

        private void skipSpaces() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        private IllegalArgumentException error(String problem) {
            return Operand.error(problem, at, text);
        }
    }

    // ---- values ------------------------------------------------------------------------------------------------

    /** A missing value is null; a number is a Long or a Double. */
    private abstract static class Node {
        abstract Object eval(Map<String, Object> record, Dyn dyn);
    }

    private static final class Literal extends Node {

        /** The literal {@code null}, which {@code ==} and {@code !=} treat apart from a missing value. */
        static final Literal NULL = new Literal(null);

        private final Object value;

        Literal(Object value) {
            this.value = value;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            return value;
        }
    }

    private static final class Value extends Node {

        private final Operand operand;

        Value(Operand operand) {
            this.operand = operand;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            Object value = operand.value(record, dyn);
            return value instanceof Number ? normalize((Number) value) : value;
        }
    }

    private static Number normalize(Number n) {
        if (n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte
            || n instanceof AtomicInteger || n instanceof AtomicLong || n instanceof LongAdder
            || n instanceof BigInteger && ((BigInteger) n).bitLength() < 64) {
            return n.longValue();
        }
        return n.doubleValue();
    }

    // ---- comparisons -------------------------------------------------------------------------------------------

    private static final class Equality extends Node {

        private final Node left;
        private final Node right;
        private final boolean wanted;

        Equality(Node left, Node right, boolean wanted) {
            this.left = left;
            this.right = right;
            this.wanted = wanted;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            if (left == Literal.NULL || right == Literal.NULL) {
                Node other = left == Literal.NULL ? right : left;
                return (other.eval(record, dyn) == null) == wanted;
            }
            Object a = left.eval(record, dyn);
            Object b = right.eval(record, dyn);
            return a != null && b != null && equal(a, b) == wanted;
        }

        private static boolean equal(Object a, Object b) {
            if (a instanceof Number && b instanceof Number) {
                return a instanceof Long && b instanceof Long ? a.equals(b)
                    : ((Number) a).doubleValue() == ((Number) b).doubleValue();
            }
            if (isText(a)) {
                if (isText(b)) {
                    return a.toString().equals(b.toString());
                }
                if (b instanceof Enum) {
                    return ((Enum<?>) b).name().equals(a.toString());
                }
            } else if (a instanceof Enum && isText(b)) {
                return ((Enum<?>) a).name().equals(b.toString());
            }
            return a.equals(b);
        }

        private static boolean isText(Object value) {
            return value instanceof CharSequence || value instanceof Character;
        }
    }

    /** {@code < <= > >=}: true when the order of two numbers is one of those asked for. */
    private static final class Order extends Node {

        private final Node left;
        private final Node right;
        private final boolean less;
        private final boolean same;
        private final boolean greater;

        Order(Node left, Node right, boolean less, boolean same, boolean greater) {
            this.left = left;
            this.right = right;
            this.less = less;
            this.same = same;
            this.greater = greater;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            Object a = left.eval(record, dyn);
            Object b = right.eval(record, dyn);
            if (!(a instanceof Number && b instanceof Number)) {
                return false;
            }
            if (a instanceof Long && b instanceof Long) {
                long x = (Long) a;
                long y = (Long) b;
                return less && x < y || same && x == y || greater && x > y;
            }
            double x = ((Number) a).doubleValue();
            double y = ((Number) b).doubleValue();
            return less && x < y || same && x == y || greater && x > y;
        }
    }

    // ---- logic and arithmetic ----------------------------------------------------------------------------------

    /** {@code ||} and {@code &&}, short-circuit; only Boolean TRUE is true. */
    private static final class Logical extends Node {

        private final Node left;
        private final Node right;
        private final boolean or;

        Logical(Node left, Node right, boolean or) {
            this.left = left;
            this.right = right;
            this.or = or;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            boolean first = Boolean.TRUE.equals(left.eval(record, dyn));
            return first == or ? or : Boolean.TRUE.equals(right.eval(record, dyn));
        }
    }

    /** True only for Boolean FALSE, so that {@code !} of a missing value is false. */
    private static final class Not extends Node {

        private final Node operand;

        Not(Node operand) {
            this.operand = operand;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            return Boolean.FALSE.equals(operand.eval(record, dyn));
        }
    }

    private static final class Negation extends Node {

        private final Node operand;

        Negation(Node operand) {
            this.operand = operand;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            Object value = operand.eval(record, dyn);
            if (value instanceof Long) {
                return -(Long) value;
            }
            return value instanceof Double ? (Object) (-(Double) value) : null;
        }
    }

    /** {@code + - * / %} of two numbers; anything else, and a division by zero, give a missing value. */
    private static final class Arithmetic extends Node {

        private final Node left;
        private final Node right;
        private final char operator;

        Arithmetic(Node left, Node right, char operator) {
            this.left = left;
            this.right = right;
            this.operator = operator;
        }

        @Override
        Object eval(Map<String, Object> record, Dyn dyn) {
            Object a = left.eval(record, dyn);
            Object b = right.eval(record, dyn);
            if (!(a instanceof Number && b instanceof Number)) {
                return null;
            }
            if ((operator == '/' || operator == '%') && ((Number) b).doubleValue() == 0) {
                return null;
            }
            if (a instanceof Long && b instanceof Long) {
                return ofLongs((Long) a, (Long) b);
            }
            return ofDoubles(((Number) a).doubleValue(), ((Number) b).doubleValue());
        }

        private Long ofLongs(long x, long y) {
            switch (operator) {
                case '+':
                    return x + y;
                case '-':
                    return x - y;
                case '*':
                    return x * y;
                case '/':
                    return x / y;
                default:
                    return x % y;
            }
        }

        private Double ofDoubles(double x, double y) {
            switch (operator) {
                case '+':
                    return x + y;
                case '-':
                    return x - y;
                case '*':
                    return x * y;
                case '/':
                    return x / y;
                default:
                    return x % y;
            }
        }
    }
}
