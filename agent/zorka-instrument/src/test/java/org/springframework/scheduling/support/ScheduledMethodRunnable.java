package org.springframework.scheduling.support;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.UndeclaredThrowableException;

/** Fake of the Spring class of 6.0 to 7.1: one run of an {@code @Scheduled} method, without its observation. */
public class ScheduledMethodRunnable implements Runnable {

    private final Object target;
    private final Method method;

    public ScheduledMethodRunnable(Object target, Method method) {
        this.target = target;
        this.method = method;
    }

    public Object getTarget() {
        return this.target;
    }

    public Method getMethod() {
        return this.method;
    }

    @Override
    public void run() {
        try {
            this.method.setAccessible(true);
            this.method.invoke(this.target);
        } catch (InvocationTargetException ex) {
            Throwable t = ex.getTargetException();
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            if (t instanceof Error) {
                throw (Error) t;
            }
            throw new UndeclaredThrowableException(t);
        } catch (IllegalAccessException ex) {
            throw new UndeclaredThrowableException(ex);
        }
    }
}
