package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.spring.integration.SiTestBase;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base of the tests of the Spring Cloud Stream Probes: the agent of {@link SiTestBase} with {@code spring/cloud}, and
 * the loader of the fake binder. The Span of {@link #outer} stands for the listener Span of a messaging client.
 */
public abstract class StreamTestBase extends SiTestBase {

    protected static final String STREAM_APP = "com.example.streamapp.StreamApp";
    protected static final String BINDING = "stream.binding.name";

    @Override
    protected String[] modules() {
        List<String> ret = new ArrayList<String>(Arrays.asList(super.modules()));
        ret.add("spring/cloud");
        return ret.toArray(new String[0]);
    }

    @Override
    protected String[] prefixes() {
        List<String> ret = new ArrayList<String>(Arrays.asList(super.prefixes()));
        ret.add("org.springframework.cloud.stream.");
        ret.add("com.example.streamapp.");
        return ret.toArray(new String[0]);
    }

    protected static MessageChannel channel() {
        return new MessageChannel() { };
    }

    protected static Consumer<Message<?>> sink() {
        return m -> { };
    }

    /** A provisioning whose producer handler does this. */
    protected static Supplier<Consumer<Message<?>>> publishing(Consumer<Message<?>> delegate) {
        return () -> delegate;
    }

    protected Object bindConsumer(MessageChannel channel, Supplier<String> name, Consumer<Message<?>> flow) {
        return app.call(STREAM_APP, "bindConsumer", channel, name, flow);
    }

    protected Object endpoint(Supplier<MessageChannel> outputChannel, Consumer<Message<?>> flow) {
        return app.call(STREAM_APP, "endpoint", outputChannel, flow);
    }

    protected void deliver(Object endpoint) {
        app.call(STREAM_APP, "deliver", endpoint, message());
    }

    protected Object bindProducer(Supplier<String> name, Supplier<Consumer<Message<?>>> provisioning) {
        return app.call(STREAM_APP, "bindProducer", name, provisioning);
    }

    protected Object handlerOutsideABinding() {
        return app.call(STREAM_APP, "handlerOutsideABinding", sink());
    }

    protected void send(Object handler) {
        app.call(STREAM_APP, "send", handler, message());
    }

    /** {@code stream.binding.name} of the emitted Spans of a Trace Type, in emission order; null where unset. */
    protected List<Object> bindingNames(String traceType) {
        List<Object> ret = new ArrayList<Object>();
        for (TraceRecord r : spans(traceType)) {
            ret.add(attr(r, BINDING));
        }
        return ret;
    }
}
