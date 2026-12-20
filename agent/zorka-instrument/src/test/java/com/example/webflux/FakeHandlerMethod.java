package com.example.webflux;

import java.lang.reflect.Method;

/** Like Spring's {@code HandlerMethod}: bean, bean type and method. */
public final class FakeHandlerMethod {

    private final Object bean;
    private final Method method;

    public FakeHandlerMethod(Object bean, String name) {
        this.bean = bean;
        try {
            this.method = bean.getClass().getMethod(name, org.springframework.web.server.ServerWebExchange.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public Object getBean() {
        return bean;
    }

    public Class<?> getBeanType() {
        return bean.getClass();
    }

    public Method getMethod() {
        return method;
    }
}
