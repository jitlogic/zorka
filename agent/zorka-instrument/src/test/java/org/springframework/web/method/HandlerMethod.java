package org.springframework.web.method;

import java.lang.reflect.Method;

/** Test stub under Spring's name: the bean type and the method of an annotated handler. */
public class HandlerMethod {

    private final Class<?> beanType;
    private final Method method;

    public HandlerMethod(Class<?> beanType, Method method) {
        this.beanType = beanType;
        this.method = method;
    }

    /** @return the handler of the bean type's method of that name and parameter types */
    public static HandlerMethod of(Class<?> beanType, String name, Class<?>... params) {
        try {
            return new HandlerMethod(beanType, beanType.getMethod(name, params));
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public Class<?> getBeanType() {
        return beanType;
    }

    public Method getMethod() {
        return method;
    }
}
