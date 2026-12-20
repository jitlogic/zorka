package com.jitlogic.zorka.instrument.ejb.fake;

import java.lang.reflect.Method;

/** Stands in for the WebLogic {@code InvocationWrapper}: {@code getMethodDescriptor().getMethod()}. */
public class FakeInvokeWrapper {

    private final Method method;

    public FakeInvokeWrapper(Method method) {
        this.method = method;
    }

    public FakeDescriptor getMethodDescriptor() {
        return new FakeDescriptor(method);
    }

    /** Stands in for the WebLogic {@code MethodDescriptor}. */
    public static class FakeDescriptor {
        private final Method method;

        FakeDescriptor(Method method) {
            this.method = method;
        }

        public Method getMethod() {
            return method;
        }
    }
}
