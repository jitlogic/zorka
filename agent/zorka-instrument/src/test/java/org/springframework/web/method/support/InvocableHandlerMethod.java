package org.springframework.web.method.support;

import java.lang.reflect.Method;

/** Test stub under Spring's name ({@code SPRING_WEB_INVOCABLE_HANDLER} hooks {@code doInvoke}). */
public class InvocableHandlerMethod {

    public Object doInvoke(Object... args) {
        return "handled " + args.length;
    }

    public Class<?> getBeanType() {
        return InvocableHandlerMethod.class;
    }

    public Method getMethod() {
        try {
            return InvocableHandlerMethod.class.getMethod("doInvoke", Object[].class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
}
