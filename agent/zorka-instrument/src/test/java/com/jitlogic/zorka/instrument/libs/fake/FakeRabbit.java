package com.jitlogic.zorka.instrument.libs.fake;

import java.util.Map;

/** Stands in for the RabbitMQ objects of {@code RabbitTemplate}/{@code AbstractMessageListenerContainer}. */
public final class FakeRabbit {

    private FakeRabbit() {
    }

    /** The AMQP connection (port, address, id). */
    public static class Connection {
        public int getPort() {
            return 5672;
        }

        /** An {@code InetAddress}, as RabbitMQ's connection has; no reverse lookup is involved. */
        public java.net.InetAddress getAddress() {
            try {
                return java.net.InetAddress.getByAddress(new byte[]{10, 0, 0, 7});
            } catch (java.net.UnknownHostException e) {
                throw new IllegalStateException(e);
            }
        }

        public String getId() {
            return "amqp-1";
        }
    }

    /** The channel. */
    public static class Channel {
        public Connection getConnection() {
            return new Connection();
        }
    }

    /** {@code MessageProperties}. */
    public static class Props {
        private final Map<String, Object> headers;

        public Props(Map<String, Object> headers) {
            this.headers = headers;
        }

        public Map<String, Object> getHeaders() {
            return headers;
        }

        public int getDeliveryMode() {
            return 2;
        }

        public String getContentType() {
            return "text/plain";
        }

        public int getPriority() {
            return 3;
        }

        public String getReceivedExchange() {
            return "orders";
        }

        public String getReceivedRoutingKey() {
            return "new";
        }
    }

    /** The message. */
    public static class Message {
        private final Props props;

        public Message(Map<String, Object> headers) {
            this.props = new Props(headers);
        }

        public Props getMessageProperties() {
            return props;
        }
    }
}
