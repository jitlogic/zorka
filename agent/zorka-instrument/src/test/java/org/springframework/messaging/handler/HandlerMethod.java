package org.springframework.messaging.handler;

import java.lang.reflect.Method;

/** Test stub under Spring's name: a bean and one of its methods. */
public class HandlerMethod {

    private final Object bean;
    private final Class<?> beanType;
    private final Method method;

    public HandlerMethod(Object bean, Method method) {
        this.bean = bean;
        this.beanType = bean.getClass();
        this.method = method;
    }

    public Object getBean() {
        return bean;
    }

    public Method getMethod() {
        return method;
    }

    public Class<?> getBeanType() {
        return beanType;
    }
}
