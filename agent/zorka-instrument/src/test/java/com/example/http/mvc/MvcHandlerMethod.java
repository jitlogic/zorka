package com.example.http.mvc;

import java.lang.reflect.Method;

/** Stands for Spring's {@code HandlerMethod}: {@code getBeanType()} and {@code getMethod()}. Not instrumented. */
public class MvcHandlerMethod {

    private final Class<?> beanType;
    private final Method method;

    public MvcHandlerMethod(Class<?> beanType, Method method) {
        this.beanType = beanType;
        this.method = method;
    }

    public Class<?> getBeanType() {
        return beanType;
    }

    public Method getMethod() {
        return method;
    }

    /** The handler method of {@link Controller#show}. */
    public static MvcHandlerMethod show() {
        try {
            return new MvcHandlerMethod(Controller.class, Controller.class.getMethod("show", String.class));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A controller class. */
    public static class Controller {
        public String show(String id) {
            return id;
        }
    }
}
