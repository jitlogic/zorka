package com.jitlogic.zorka.instrument.ejb.fake;

import java.lang.reflect.Method;

/** Stands in for the JBoss {@code Invocation}: {@code getMethod()} and {@code getArguments()}. */
public class FakeInvocation {

    private final Method method;
    private final Object[] arguments;

    public FakeInvocation(Method method, Object... arguments) {
        this.method = method;
        this.arguments = arguments;
    }

    public Method getMethod() {
        return method;
    }

    public Object[] getArguments() {
        return arguments;
    }
}
