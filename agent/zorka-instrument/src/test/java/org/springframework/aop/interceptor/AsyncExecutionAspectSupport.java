package org.springframework.aop.interceptor;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/** Fake of the Spring class with the members the Probes use, in the shape of Spring Framework 7.1. */
public abstract class AsyncExecutionAspectSupport {

    private final Executor defaultExecutor;

    private final Map<Method, Executor> executors = new ConcurrentHashMap<>(16);

    /** What the {@code AsyncUncaughtExceptionHandler} received. */
    public final List<Throwable> uncaught = new CopyOnWriteArrayList<>();

    protected AsyncExecutionAspectSupport(Executor defaultExecutor) {
        this.defaultExecutor = defaultExecutor;
    }

    protected Executor determineAsyncExecutor(Method method) {
        return executors.computeIfAbsent(method, m -> defaultExecutor);
    }

    protected Object doSubmit(Callable<Object> task, Executor executor, Class<?> returnType) {
        FutureTask<Object> future = new FutureTask<>(task);
        executor.execute(future);
        return Future.class.isAssignableFrom(returnType) ? future : null;
    }

    protected void handleError(Throwable ex, Method method, Object... params) throws Exception {
        if (Future.class.isAssignableFrom(method.getReturnType())) {
            if (ex instanceof Error) {
                throw (Error) ex;
            }
            throw (Exception) ex;
        }
        uncaught.add(ex);
    }
}
