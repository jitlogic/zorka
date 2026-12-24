package org.springframework.integration.gateway;

import org.aopalliance.intercept.MethodInvocation;
import org.springframework.integration.context.IntegrationObjectSupport;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Fake of the proxy behind a messaging gateway interface: each call goes through a nested gateway. The type is that of
 * Spring Integration 7; 6.x gives null.
 */
public class GatewayProxyFactoryBean extends IntegrationObjectSupport {

    private final Class<?> serviceInterface;
    private final Function<Object, Object> flow;

    public GatewayProxyFactoryBean(Supplier<String> name, Class<?> serviceInterface, Function<Object, Object> flow) {
        super(name, () -> "messaging-gateway-proxy");
        this.serviceInterface = serviceInterface;
        this.flow = flow;
    }

    public Class<?> getObjectType() {
        return serviceInterface;
    }

    public Object invoke(MethodInvocation invocation) throws Throwable {
        MethodInvocationGateway gateway = new MethodInvocationGateway(flow);
        Object[] args = invocation != null ? invocation.getArguments() : null;
        Object request = args != null && args.length > 0 ? args[0] : null;
        if (invocation != null && invocation.getMethod() != null
            && invocation.getMethod().getReturnType() == void.class) {
            gateway.send(request);
            return null;
        }
        return gateway.sendAndReceive(request);
    }

    private static final class MethodInvocationGateway extends MessagingGatewaySupport {

        MethodInvocationGateway(Function<Object, Object> flow) {
            super(() -> "orderGateway#process(String)", () -> "gateway", flow);
        }
    }
}
