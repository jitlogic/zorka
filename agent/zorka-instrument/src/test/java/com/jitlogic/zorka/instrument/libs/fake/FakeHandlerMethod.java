package com.jitlogic.zorka.instrument.libs.fake;

import java.lang.reflect.Method;

/** Stands in for Spring's {@code InvocableHandlerMethod} (beanType, method). */
public class FakeHandlerMethod {

    /** The "controller" class. */
    public static class ShopController {
        public String cart(String user, int n) {
            return user + n;
        }
    }

    private final Method method;

    public FakeHandlerMethod() {
        try {
            this.method = ShopController.class.getMethod("cart", String.class, int.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    public Class<?> getBeanType() {
        return ShopController.class;
    }

    public Method getMethod() {
        return method;
    }
}
