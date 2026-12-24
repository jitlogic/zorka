package com.jitlogic.zorka.instrument.annotations;

import java.util.Map;
import java.util.Set;

/** Which calls of a method count as failed: its {@code @Failure} annotations. Immutable. */
final class FailureRules {

    /** The error type of a failure without one, as in the OpenTelemetry conventions. */
    static final String OTHER = "_OTHER";

    /** A condition that makes a normal return a failure. */
    static final class Rule {
        final Value when;
        final Value type;

        /** @param type error type, null for {@link #OTHER} */
        Rule(Value when, Value type) {
            this.when = when;
            this.type = type;
        }
    }

    private final Rule[] rules;
    private final Set<String> ignored;

    /** @param ignored class names of exceptions that, with their subclasses, are no failures */
    FailureRules(Rule[] rules, Set<String> ignored) {
        this.rules = rules;
        this.ignored = ignored;
    }

    /** @return the error type of a call that has ended, null when it did not fail; the exception is in field {@code error} */
    String errorType(Call call, Map<String, Object> record) {
        if (call.threw) {
            Object error = record.get("error");
            return error == null ? OTHER : isIgnored(error.getClass()) ? null : error.getClass().getName();
        }
        for (Rule rule : rules) {
            if (Boolean.TRUE.equals(rule.when.get(call, record))) {
                Object type = rule.type != null ? rule.type.get(call, record) : null;
                return type == null || type.equals("") ? OTHER : (String) type;
            }
        }
        return null;
    }

    /** By name: the classes of the annotation are not loaded. */
    private boolean isIgnored(Class<?> thrown) {
        if (!ignored.isEmpty()) {
            for (Class<?> c = thrown; c != null; c = c.getSuperclass()) {
                if (ignored.contains(c.getName())) {
                    return true;
                }
            }
        }
        return false;
    }
}
