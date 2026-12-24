package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Something an annotation reads from a call: a text, an argument or result as it is, a condition or a number. It is
 * read once per call, at entry when it uses only parameters and {@code self}, else at exit, and kept in the
 * {@link Call}. Immutable.
 */
abstract class Value {

    /** Kept for a value that was read and is missing. */
    private static final Object MISSING = new Object();

    /** Index in {@link Call#values}. */
    private final int slot;

    /** Names it uses. */
    private final Set<String> names;

    /** Record field of the parameter that {@code arg} means here, or null. */
    private final String arg;

    /** Read when the method ends. */
    private final boolean atExit;

    /** Has a value after a return, after an exception. */
    private final boolean onReturn;
    private final boolean onError;

    /**
     * @param names names used, {@code arg} as it is
     * @param arg   record field of the annotated parameter, or null
     * @param split true when a value that uses only {@code result} is missing after an exception, and one that uses
     *              only {@code error} after a return; a condition or number copes with a missing name itself
     */
    Value(int slot, Set<String> names, String arg, boolean split) {
        this.slot = slot;
        this.names = names;
        this.arg = arg;
        boolean result = names.contains("result");
        boolean error = names.contains("error");
        this.atExit = isAtExit(names);
        this.onReturn = !split || result || !error;
        this.onError = !split || error || !result;
    }

    /** True for names that have a value only when the method ends. */
    static boolean isAtExit(Set<String> names) {
        return names.contains("result") || names.contains("error") || names.contains("time");
    }

    /** Names used, without {@code arg}. */
    void addFieldsTo(Set<String> fields) {
        for (String name : names) {
            fields.add(name.equals("arg") && arg != null ? arg : name);
        }
    }

    boolean atExit() {
        return atExit;
    }

    /** True when the value is the same for every call: {@link #get} may be given null for both arguments. */
    boolean constant() {
        return false;
    }

    /**
     * The value for this call, null when it is missing. The first call reads it, so {@link MethodProbe#enter} asks for
     * every value of the entry that is needed later. Never throws.
     */
    Object get(Call call, Map<String, Object> record) {
        Object value = call.values[slot];
        if (value == null) {
            value = readNow(call, record);
            call.values[slot] = value != null ? value : MISSING;
        }
        return value != MISSING ? value : null;
    }

    private Object readNow(Call call, Map<String, Object> record) {
        if (atExit && !(call.threw ? onError : onReturn)) {
            return null;
        }
        try {
            if (arg != null) {
                record.put("arg", record.get(arg));
            }
            return read(record);
        } catch (Throwable e) {
            // application code runs here: getters and toString()
            return null;
        }
    }

    /** Reads the value; may throw. */
    abstract Object read(Map<String, Object> record);

    /** A value that uses no names; known at both ends of a call. */
    static final class Constant extends Value {

        private final Object value;

        /** @param value the value, null for a missing one */
        Constant(Object value) {
            super(-1, Collections.<String>emptySet(), null, false);
            this.value = value;
        }

        @Override
        boolean constant() {
            return true;
        }

        @Override
        Object get(Call call, Map<String, Object> record) {
            return value;
        }

        @Override
        Object read(Map<String, Object> record) {
            return value;
        }
    }

    /** Record field the formatter writes to. */
    static final String TEXT_FIELD = ".TEXT";

    /** A text with expressions. */
    static final class Text extends Value {

        private final SpyProcessor format;
        private final int max;

        /** @param format writes the text to {@link #TEXT_FIELD} */
        Text(int slot, Set<String> names, String arg, SpyProcessor format, int max) {
            super(slot, names, arg, true);
            this.format = format;
            this.max = max;
        }

        @Override
        Object read(Map<String, Object> record) {
            return format(format, record, max);
        }
    }

    private static String format(SpyProcessor format, Map<String, Object> record, int max) {
        format.process(record);
        return cut((String) record.get(TEXT_FIELD), max);
    }

    static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** A condition, true or false. */
    static final class Condition extends Value {

        private final Expression expression;

        Condition(int slot, Expression expression) {
            super(slot, expression.names(), null, false);
            this.expression = expression;
        }

        @Override
        Object read(Map<String, Object> record) {
            return expression.test(record);
        }
    }

    /** A finite {@code Long} or {@code Double}. */
    static final class Num extends Value {

        private final Expression expression;

        Num(int slot, Expression expression) {
            super(slot, expression.names(), null, false);
            this.expression = expression;
        }

        @Override
        Object read(Map<String, Object> record) {
            return expression.number(record);
        }
    }

    /**
     * An argument or the result. Numbers, booleans and texts stay what they are; anything else becomes text at once, as
     * the tracer serializes attributes later, when the object may have changed.
     */
    static final class Raw extends Value {

        private final String field;
        private final SpyProcessor format;
        private final int max;

        /** @param format writes the text of {@code field} to {@link #TEXT_FIELD} */
        Raw(int slot, Set<String> names, String field, SpyProcessor format, int max) {
            super(slot, names, null, true);
            this.field = field;
            this.format = format;
            this.max = max;
        }

        @Override
        Object read(Map<String, Object> record) {
            Object value = record.get(field);
            if (value instanceof String) {
                return cut((String) value, max);
            }
            if (value == null || value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Double || value instanceof Float || value instanceof Short || value instanceof Byte) {
                return value;
            }
            return format(format, record, max);
        }
    }
}
