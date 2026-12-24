package com.example.siapp;

import com.example.http.OuterClient;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.integration.endpoint.AbstractPollingEndpoint;
import org.springframework.integration.endpoint.MessageProducerSupport;
import org.springframework.integration.gateway.GatewayProxyFactoryBean;
import org.springframework.integration.gateway.MessagingGatewaySupport;
import org.springframework.integration.handler.AbstractMessageHandler;
import org.springframework.messaging.Message;

import java.util.HashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Components of an application over the Spring Integration fakes. The tests call the static methods through
 * {@code TransformingLoader.call}; what a component's flow does comes from the test, as a lambda, so nesting is made by
 * nesting the calls.
 */
public final class SiApp {

    private SiApp() {
    }

    /** One message through a handler. */
    public static void handle(Supplier<String> name, Supplier<String> type, Message<?> message, Runnable body) {
        new Handler(name, type, body).handleMessage(message);
    }

    /** One message from a message-driven adapter. */
    public static void produce(Supplier<String> name, Message<?> message, Consumer<Message<?>> flow) {
        new Producer(name, flow).deliver(message);
    }

    /** One request through an inbound gateway, by the name of the protected method it calls. */
    public static Object exchange(String method, Supplier<String> name, Object request,
                                  Function<Object, Object> flow) {
        return new InboundGateway(name, flow).exchange(method, request);
    }

    /** One call of a gateway interface's method. */
    public static Object invoke(Supplier<String> name, Class<?> type, MethodInvocation invocation,
                                Function<Object, Object> flow) throws Throwable {
        return new GatewayProxyFactoryBean(name, type, flow).invoke(invocation);
    }

    /** One poll of a source. */
    public static Object poll(Supplier<String> name, Supplier<Message<?>> source, Consumer<Message<?>> flow) {
        return new Poller(name, source, flow).poll();
    }

    /** Runs the body inside an outer HTTP client Span. */
    public static void outer(Runnable body) {
        new OuterClient((headers, url) -> {
            body.run();
            return 200;
        }).execute(new HashMap<String, String>(), "http://localhost/outer", 1);
    }

    static final class Handler extends AbstractMessageHandler {

        private final Runnable body;

        Handler(Supplier<String> name, Supplier<String> type, Runnable body) {
            super(name, type);
            this.body = body;
        }

        @Override
        protected void handleMessageInternal(Message<?> message) {
            body.run();
        }
    }

    static final class Producer extends MessageProducerSupport {

        Producer(Supplier<String> name, Consumer<Message<?>> flow) {
            super(name, () -> "message-producer", flow);
        }

        void deliver(Message<?> message) {
            sendMessage(message);
        }
    }

    static final class InboundGateway extends MessagingGatewaySupport {

        InboundGateway(Supplier<String> name, Function<Object, Object> flow) {
            super(name, () -> "jms:inbound-gateway", flow);
        }

        Object exchange(String method, Object request) {
            switch (method) {
                case "send":
                    send(request);
                    return null;
                case "sendAndReceive":
                    return sendAndReceive(request);
                default:
                    return sendAndReceiveMessage(request);
            }
        }
    }

    static final class Poller extends AbstractPollingEndpoint {

        private final Supplier<Message<?>> source;
        private final Consumer<Message<?>> flow;

        Poller(Supplier<String> name, Supplier<Message<?>> source, Consumer<Message<?>> flow) {
            super(name, () -> "inbound-channel-adapter");
            this.source = source;
            this.flow = flow;
        }

        @Override
        protected Message<?> receiveMessage() {
            return source.get();
        }

        @Override
        protected void handleMessage(Message<?> message) {
            flow.accept(message);
        }
    }
}
