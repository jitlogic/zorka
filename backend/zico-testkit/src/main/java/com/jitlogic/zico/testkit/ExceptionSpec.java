package com.jitlogic.zico.testkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Exception thrown by a Method Call, as the Local Tracer writes it (no cause). Fluent and reusable. */
public final class ExceptionSpec {

    /** One stack frame. */
    public record Frame(String className, String method, String file, int line) {
        public Frame {
            Objects.requireNonNull(className, "className");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(file, "file");
        }
    }

    private final String className;
    private final String message;
    private final List<Frame> frames = new ArrayList<>();

    private ExceptionSpec(String className, String message) {
        this.className = Objects.requireNonNull(className, "className");
        this.message = message;
    }

    /** {@code message} may be {@code null}; it is then written as {@code "null"}, as the agent does. */
    public static ExceptionSpec of(String className, String message) {
        return new ExceptionSpec(className, message);
    }

    /** Appends a stack frame (innermost first). */
    public ExceptionSpec frame(String className, String method, String file, int line) {
        frames.add(new Frame(className, method, file, line));
        return this;
    }

    public String className() {
        return className;
    }

    public String message() {
        return message;
    }

    public List<Frame> frames() {
        return Collections.unmodifiableList(frames);
    }
}
