package com.example.redisapp;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.Record;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.adapter.HandlerMethodMessageListenerAdapter;
import org.springframework.data.redis.listener.adapter.MessageListenerAdapter;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.messaging.handler.HandlerMethod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Messages and records delivered to listeners by the fakes of Spring Data Redis. {@link #RECEIVED} holds, in order,
 * the objects the listeners were given; every listener makes exactly one call on its message or record.
 */
public final class ListenerScenarios {

    public static final String CHANNEL = "secret-channel";
    public static final String PATTERN = "secret-pattern.*";
    public static final String BODY = "secret-body";

    private static final List<Object> RECEIVED = Collections.synchronizedList(new ArrayList<Object>());
    /** What the listeners throw; null for none. */
    private static volatile RuntimeException failure;

    private ListenerScenarios() {
    }

    private static void received(Object... args) {
        Collections.addAll(RECEIVED, args);
        if (failure != null) {
            throw failure;
        }
    }

    public static List<Object> received() {
        return new ArrayList<Object>(RECEIVED);
    }

    public static void failWith(RuntimeException e) {
        failure = e;
    }

    // Messages and records that count every call of their methods

    private abstract static class Counted {
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public String toString() {
            calls.incrementAndGet();
            return "secret-string";
        }

        @Override
        public boolean equals(Object obj) {
            calls.incrementAndGet();
            return this == obj;
        }

        @Override
        public int hashCode() {
            calls.incrementAndGet();
            return 1;
        }
    }

    private static final class CountedMessage extends Counted implements Message {
        @Override
        public byte[] getBody() {
            calls.incrementAndGet();
            return BODY.getBytes();
        }

        @Override
        public byte[] getChannel() {
            calls.incrementAndGet();
            return CHANNEL.getBytes();
        }
    }

    private static final class CountedRecord extends Counted implements MapRecord<String, String, String> {
        @Override
        public String getStream() {
            calls.incrementAndGet();
            return CHANNEL;
        }

        @Override
        public Map<String, String> getValue() {
            calls.incrementAndGet();
            return Collections.singletonMap("secret-field", BODY);
        }
    }

    public static Object message() {
        return new CountedMessage();
    }

    public static Object record() {
        return new CountedRecord();
    }

    /** Calls made on a message or record so far. */
    public static int calls(Object counted) {
        return ((Counted) counted).calls.get();
    }

    // Pub/sub listeners

    public static class PlainListener implements MessageListener {
        @Override
        public void onMessage(Message message, byte[] pattern) {
            message.getBody();
            received(message, pattern);
        }
    }

    /** No method of it may be called but the listener's own. */
    public static final class HostileListener extends PlainListener {
        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }

        @Override
        public boolean equals(Object obj) {
            throw new IllegalStateException("equals");
        }

        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode");
        }
    }

    public static class Pojo {
        public void handleMessage(String body, String channel) {
            received(body, channel);
        }

        public void take(String body, String channel) {
            received(body, channel);
        }

        public void annotated(String body) {
            received(body);
        }
    }

    public static final class HostilePojo extends Pojo {
        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }

        @Override
        public boolean equals(Object obj) {
            throw new IllegalStateException("equals");
        }

        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode");
        }
    }

    /** An adapter that is its own delegate. */
    public static class OwnAdapter extends MessageListenerAdapter {
        public void handleMessage(String body, String channel) {
            received(body, channel);
        }
    }

    public static final class HostileAdapter extends MessageListenerAdapter {
        public HostileAdapter(Object delegate) {
            super(delegate, "take");
        }

        @Override
        public Object getDelegate() {
            throw new IllegalStateException("getDelegate");
        }

        @Override
        protected String getDefaultListenerMethod() {
            throw new IllegalStateException("getDefaultListenerMethod");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }

        @Override
        public boolean equals(Object obj) {
            throw new IllegalStateException("equals");
        }

        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode");
        }
    }

    /** A handler method whose getters the application overrides. */
    private static final class HostileHandlerMethod extends HandlerMethod {
        private final AtomicInteger calls = new AtomicInteger();

        HostileHandlerMethod(Object bean) throws NoSuchMethodException {
            super(bean, Pojo.class.getMethod("annotated", String.class));
        }

        @Override
        public java.lang.reflect.Method getMethod() {
            if (calls.incrementAndGet() > 1) {
                throw new IllegalStateException("getMethod");
            }
            return super.getMethod();
        }

        @Override
        public Class<?> getBeanType() {
            throw new IllegalStateException("getBeanType");
        }
    }

    public static Object listener(String kind) throws Exception {
        switch (kind) {
            case "plain":
                return new PlainListener();
            case "hostile":
                return new HostileListener();
            case "lambda":
                return (MessageListener) (message, pattern) -> {
                    message.getBody();
                    received(message, pattern);
                };
            case "adapter":
                return new MessageListenerAdapter(new Pojo());
            case "adapter-method":
                return new MessageListenerAdapter(new Pojo(), "take");
            case "adapter-missing-method":
                return new MessageListenerAdapter(new Pojo(), "missing");
            case "adapter-listener":
                return new MessageListenerAdapter(new PlainListener(), "take");
            case "adapter-own":
                return new OwnAdapter();
            case "adapter-hostile":
                return new HostileAdapter(new HostilePojo());
            case "annotated":
                return new HandlerMethodMessageListenerAdapter(
                    new HandlerMethod(new Pojo(), Pojo.class.getMethod("annotated", String.class)));
            case "annotated-hostile":
                return new HandlerMethodMessageListenerAdapter(new HostileHandlerMethod(new Pojo()));
            default:
                throw new IllegalArgumentException(kind);
        }
    }

    public static Throwable logged(Object adapter) {
        return ((MessageListenerAdapter) adapter).logged;
    }

    /** One message to one listener; a null handler ignores the errors. */
    public static void deliver(Object listener, Object message, byte[] pattern, Consumer<Throwable> errors) {
        new RedisMessageListenerContainer(errors).deliver((MessageListener) listener, (Message) message, pattern);
    }

    /** As {@link #deliver}, inside the Span of a pipeline. */
    public static void deliverInSpan(Object listener, Object message, Consumer<Throwable> errors) {
        inSpan(() -> deliver(listener, message, null, errors));
    }

    /** The application calls the listener by itself, inside the Span of a pipeline. */
    public static void callInSpan(Object listener, Object message) {
        inSpan(() -> ((MessageListener) listener).onMessage((Message) message, null));
    }

    private static void inSpan(Runnable work) {
        RedisCallback callback = () -> {
            work.run();
            return Collections.<Object>emptyList();
        };
        new StringRedisTemplate().executePipelined(callback);
    }

    // Stream listeners

    /** javac adds the bridge {@code onMessage(Record)}. */
    public static class MapListener implements StreamListener<String, MapRecord<String, String, String>> {
        @Override
        public void onMessage(MapRecord<String, String, String> message) {
            message.getValue();
            received(message);
        }
    }

    public static final class RecordListener implements StreamListener<String, Record<String, ?>> {
        @Override
        public void onMessage(Record<String, ?> message) {
            message.getValue();
            received(message);
        }
    }

    public abstract static class BaseListener implements StreamListener<String, MapRecord<String, String, String>> {
        @Override
        public void onMessage(MapRecord<String, String, String> message) {
            message.getValue();
            received(message);
        }
    }

    public static final class InheritingListener extends BaseListener {
    }

    public static final class DelegatingListener implements StreamListener<String, MapRecord<String, String, String>> {
        private final MapListener delegate = new MapListener();

        @Override
        public void onMessage(MapRecord<String, String, String> message) {
            delegate.onMessage(message);
        }
    }

    public static final class HostileStreamListener extends BaseListener {
        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }

        @Override
        public boolean equals(Object obj) {
            throw new IllegalStateException("equals");
        }

        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode");
        }
    }

    /** One record to a listener, as the poll task calls it. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void emit(String kind, Object record) {
        StreamListener listener;
        switch (kind) {
            case "map":
                listener = new MapListener();
                break;
            case "record":
                listener = new RecordListener();
                break;
            case "inheriting":
                listener = new InheritingListener();
                break;
            case "delegating":
                listener = new DelegatingListener();
                break;
            case "hostile":
                listener = new HostileStreamListener();
                break;
            default:
                throw new IllegalArgumentException(kind);
        }
        listener.onMessage((Record) record);
    }
}
