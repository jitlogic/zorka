package com.rabbitmq.stream.codec;

import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Properties;

import java.util.LinkedHashMap;
import java.util.Map;

/** The default codec of stream-client 0.8.0 to 1.6.0 (outer class and its two nested message classes). */
public final class QpidProtonCodec {

    private QpidProtonCodec() {
    }

    /** Stand-in for {@code org.apache.qpid.proton.amqp.messaging.ApplicationProperties}. */
    public static final class ApplicationProps {
        private final Map<String, Object> value;

        ApplicationProps(Map<String, Object> value) {
            this.value = value;
        }

        public Map<String, Object> getValue() {
            return value;
        }
    }

    /** Stand-in for {@code org.apache.qpid.proton.message.Message}: what is encoded. */
    public static final class ProtonMessage {
        private final ApplicationProps props;
        private final Object id;

        ProtonMessage(ApplicationProps props, Object id) {
            this.props = props;
            this.id = id;
        }

        public ApplicationProps getApplicationProperties() {
            return props;
        }

        public Object getMessageId() {
            return id;
        }
    }

    /** Not public, as in the client. */
    static final class QpidProtonAmqpMessageWrapper implements Message {

        private final ProtonMessage message;
        private Map<String, Object> applicationProperties;

        QpidProtonAmqpMessageWrapper(ProtonMessage message) {
            this.message = message;
        }

        @Override
        public Properties getProperties() {
            return () -> message.getMessageId();
        }

        /** A lazy copy: a put into it is not encoded. */
        @Override
        public Map<String, Object> getApplicationProperties() {
            if (applicationProperties == null && message.getApplicationProperties() != null) {
                applicationProperties = new LinkedHashMap<String, Object>(message.getApplicationProperties().getValue());
            }
            return applicationProperties;
        }

        @Override
        public byte[] getBodyAsBinary() {
            return new byte[0];
        }
    }

    /** A message as the codec builds it; {@code props} null: built without application properties. */
    public static Message wrap(Map<String, Object> props, Object messageId) {
        return new QpidProtonAmqpMessageWrapper(new ProtonMessage(
            props != null ? new ApplicationProps(new LinkedHashMap<String, Object>(props)) : null, messageId));
    }

    /** The application properties as they are encoded; null without any. */
    public static Map<String, Object> encoded(Message m) {
        ApplicationProps p = ((QpidProtonAmqpMessageWrapper) m).message.getApplicationProperties();
        return p != null ? p.getValue() : null;
    }
}
