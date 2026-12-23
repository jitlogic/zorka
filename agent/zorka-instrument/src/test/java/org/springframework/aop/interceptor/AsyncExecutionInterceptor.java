package org.springframework.aop.interceptor;

import org.aopalliance.intercept.MethodInvocation;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;

/**
 * Fake of the Spring class; {@code invoke} builds the task as Spring Framework 6.0–7.1 does, so that javac emits the
 * same {@code lambda$invoke$0(MethodInvocation, Method)}.
 */
public class AsyncExecutionInterceptor extends AsyncExecutionAspectSupport {

    public AsyncExecutionInterceptor(Executor defaultExecutor) {
        super(defaultExecutor);
    }

    public Object invoke(final MethodInvocation invocation) throws Throwable {
        final Method userMethod = invocation.getMethod();
        Executor executor = determineAsyncExecutor(userMethod);

        Callable<Object> task = () -> {
            try {
                Object result = invocation.proceed();
                if (result instanceof Future) {
                    return ((Future<?>) result).get();
                }
            }
            catch (ExecutionException ex) {
                Throwable cause = ex.getCause();
                handleError(cause == null ? ex : cause, userMethod, invocation.getArguments());
            }
            catch (Throwable ex) {
                handleError(ex, userMethod, invocation.getArguments());
            }
            return null;
        };

        return doSubmit(task, executor, userMethod.getReturnType());
    }
}
