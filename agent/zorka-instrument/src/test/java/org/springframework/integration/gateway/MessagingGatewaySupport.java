package org.springframework.integration.gateway;

import org.springframework.integration.context.IntegrationObjectSupport;

import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.messaging.Message;

/**
 * Fake of the base of inbound gateways; {@code flow} stands for the request channel and gives the reply. As in Spring
 * Integration, a private overload with one more argument is behind both {@code sendAndReceive*} methods.
 */
public abstract class MessagingGatewaySupport extends IntegrationObjectSupport {

    private final Function<Object, Object> flow;

    protected MessagingGatewaySupport(Supplier<String> name, Supplier<String> type, Function<Object, Object> flow) {
        super(name, type);
        this.flow = flow;
    }

    protected void send(Object object) {
        flow.apply(object);
    }

    protected Object sendAndReceive(Object object) {
        return sendAndReceive(object, true);
    }

    protected Message<?> sendAndReceiveMessage(Object object) {
        return (Message<?>) sendAndReceive(object, false);
    }

    private Object sendAndReceive(Object object, boolean shouldConvert) {
        return flow.apply(object);
    }
}
