package com.example.asyncapp;

import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.interceptor.AsyncExecutionInterceptor;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;

/** Entry points of the fake application for the tests, with JDK types only. */
public final class AsyncScenarios {

    private AsyncScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /** An executor over {@code delegate}: with a bean name, else with a prefix, else with neither (null). */
    public static Executor executor(Executor delegate, String prefix, String beanName) {
        return beanName != null ? new AsyncExecutors.Pooled(delegate, prefix, beanName)
            : prefix != null ? new AsyncExecutors.Prefixed(delegate, prefix) : new AsyncExecutors.Adapter(delegate);
    }

    /** The interceptor of a proxy whose {@code @Async} methods run on {@code executor}. */
    public static Object interceptor(Executor executor) {
        return new AsyncExecutionInterceptor(executor);
    }

    /** Calls the {@code @Async} method {@code Worker.<method>} through the interceptor, as a Spring proxy does. */
    public static Object call(Object interceptor, String method, Callable<?> body) throws Throwable {
        return ((AsyncExecutionInterceptor) interceptor).invoke(
            new Invocation(new Worker(), Worker.class.getMethod(method, Callable.class), body));
    }

    /** What the interceptor's uncaught-exception handler received. */
    public static List<Throwable> uncaught(Object interceptor) {
        return ((AsyncExecutionInterceptor) interceptor).uncaught;
    }

    private static final class Invocation implements MethodInvocation {

        private final Object target;
        private final Method method;
        private final Object[] args;

        Invocation(Object target, Method method, Object... args) {
            this.target = target;
            this.method = method;
            this.args = args;
        }

        @Override
        public Method getMethod() {
            return method;
        }

        @Override
        public Object[] getArguments() {
            return args;
        }

        @Override
        public Object proceed() throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }
}
