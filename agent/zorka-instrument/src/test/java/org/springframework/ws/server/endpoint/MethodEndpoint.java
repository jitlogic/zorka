package org.springframework.ws.server.endpoint;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/**
 * Test fixture under Spring WS's name: the endpoint of an {@code @Endpoint} method, a bean (possibly a proxy) and the
 * method. {@code getMethod()} returns what it was given (a {@code Method}, or a hostile value), or throws
 * {@link InjectedFault} when {@code failGetMethod}.
 */
public final class MethodEndpoint {

    private final Object bean;
    private final Object method;
    private final boolean failGetMethod;

    public MethodEndpoint(Object bean, Object method, boolean failGetMethod) {
        this.bean = bean;
        this.method = method;
        this.failGetMethod = failGetMethod;
    }

    public Object getBean() {
        return bean;
    }

    public Object getMethod() {
        if (failGetMethod) {
            throw new InjectedFault("MethodEndpoint.getMethod");
        }
        return method;
    }
}
