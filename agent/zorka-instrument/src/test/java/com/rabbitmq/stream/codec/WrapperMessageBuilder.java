package com.rabbitmq.stream.codec;

import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Properties;

import java.util.LinkedHashMap;
import java.util.Map;

/** The message builder of the internal codec of stream-client 1.12.0. */
public final class WrapperMessageBuilder {

    private WrapperMessageBuilder() {
    }

    /** Not public, as in the client. */
    static final class SimpleMessage implements Message {

        private final Map<String, Object> applicationProperties;
        private final Object id;

        SimpleMessage(Map<String, Object> applicationProperties, Object id) {
            this.applicationProperties = applicationProperties;
            this.id = id;
        }

        @Override
        public Properties getProperties() {
            return () -> id;
        }

        @Override
        public Map<String, Object> getApplicationProperties() {
            return applicationProperties;
        }

        @Override
        public byte[] getBodyAsBinary() {
            return new byte[0];
        }
    }

    /** A message; {@code props} null: built without application properties. */
    public static Message simple(Map<String, Object> props, Object messageId) {
        return new SimpleMessage(props != null ? new LinkedHashMap<String, Object>(props) : null, messageId);
    }

    /** The application properties as they are encoded; null without any. */
    public static Map<String, Object> encoded(Message m) {
        return ((SimpleMessage) m).applicationProperties;
    }

    /** A message whose getters, {@code toString} included, all throw. */
    public static Message hostile() {
        return new HostileMessage();
    }

    static final class HostileMessage implements Message {

        @Override
        public Properties getProperties() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public Map<String, Object> getApplicationProperties() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public byte[] getBodyAsBinary() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("hostile");
        }
    }
}
