package com.example.streamapp;

import org.springframework.cloud.stream.binder.AbstractMessageChannelBinder;
import org.springframework.cloud.stream.binder.ConsumerProperties;
import org.springframework.cloud.stream.binder.ProducerProperties;
import org.springframework.integration.endpoint.MessageProducerSupport;
import org.springframework.integration.handler.AbstractMessageHandler;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A binder over the Spring Cloud Stream and Spring Integration fakes. The tests call the static methods through
 * {@code TransformingLoader.call}. A binding name is a supplier, asked on each read of the properties; a null supplier
 * stands for null properties.
 */
public final class StreamApp {

    private StreamApp() {
    }

    /** @return the inbound adapter of the binding */
    public static Object bindConsumer(MessageChannel channel, Supplier<String> bindingName,
                                      Consumer<Message<?>> flow) {
        ConsumerProperties properties = bindingName == null ? null : new ConsumerProperties() {
            @Override
            public String getBindingName() {
                return bindingName.get();
            }
        };
        return new Binder(() -> null, flow).bindConsumer("in.destination", "group", channel, properties);
    }

    /** An adapter of no binding, whose output channel the supplier gives. */
    public static Object endpoint(Supplier<MessageChannel> outputChannel, Consumer<Message<?>> flow) {
        return new Endpoint(outputChannel, flow);
    }

    public static void deliver(Object endpoint, Message<?> message) {
        ((Endpoint) endpoint).deliver(message);
    }

    /** @return the handler of the binding; {@code provisioning} gives what it delegates to */
    public static Object bindProducer(Supplier<String> bindingName, Supplier<Consumer<Message<?>>> provisioning) {
        ProducerProperties properties = bindingName == null ? null : new ProducerProperties() {
            @Override
            public String getBindingName() {
                return bindingName.get();
            }
        };
        return new Binder(provisioning, null).bindProducer("out.destination", new MessageChannel() { }, properties);
    }

    public static Object handlerOutsideABinding(Consumer<Message<?>> delegate) {
        return new Binder(() -> null, null).handlerOutsideABinding(delegate);
    }

    public static void send(Object handler, Message<?> message) {
        ((AbstractMessageHandler) handler).handleMessage(message);
    }

    static final class Binder extends AbstractMessageChannelBinder<ConsumerProperties, ProducerProperties> {

        private final Supplier<Consumer<Message<?>>> provisioning;
        private final Consumer<Message<?>> flow;

        Binder(Supplier<Consumer<Message<?>>> provisioning, Consumer<Message<?>> flow) {
            this.provisioning = provisioning;
            this.flow = flow;
        }

        @Override
        protected Object createConsumerEndpoint(MessageChannel inputChannel) {
            return new Endpoint(() -> inputChannel, flow);
        }

        @Override
        protected Consumer<Message<?>> createProducerMessageHandler(String destination) {
            return provisioning.get();
        }
    }

    static final class Endpoint extends MessageProducerSupport {

        private final Supplier<MessageChannel> outputChannel;

        Endpoint(Supplier<MessageChannel> outputChannel, Consumer<Message<?>> flow) {
            super(() -> "adapter", () -> "message-producer", flow);
            this.outputChannel = outputChannel;
        }

        @Override
        public MessageChannel getOutputChannel() {
            return outputChannel.get();
        }

        void deliver(Message<?> message) {
            sendMessage(message);
        }
    }
}
