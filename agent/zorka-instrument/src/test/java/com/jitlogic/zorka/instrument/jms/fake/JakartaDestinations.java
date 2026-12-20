package com.jitlogic.zorka.instrument.jms.fake;

/**
 * Destinations of the {@code jakarta.jms} stand-ins: plain ones implement the API interface directly, temporary ones
 * only through a vendor-like superclass (as Artemis' and ActiveMQ Classic's temporary queues do).
 */
public final class JakartaDestinations {

    private JakartaDestinations() {
    }

    public static jakarta.jms.Queue queue(String name) {
        return new PlainQueue(name);
    }

    public static jakarta.jms.Topic topic(String name) {
        return new PlainTopic(name);
    }

    public static Object temporaryQueue(String name) {
        return new VendorTemporaryQueue(name);
    }

    public static Object temporaryTopic(String name) {
        return new VendorTemporaryTopic(name);
    }

    /** A destination that is neither a queue nor a topic. */
    public static Object plain() {
        return new jakarta.jms.Destination() {
        };
    }

    public static class PlainQueue implements jakarta.jms.Queue {
        private final String name;

        PlainQueue(String name) {
            this.name = name;
        }

        @Override
        public String getQueueName() {
            return name;
        }
    }

    public static class PlainTopic implements jakarta.jms.Topic {
        private final String name;

        PlainTopic(String name) {
            this.name = name;
        }

        @Override
        public String getTopicName() {
            return name;
        }
    }

    public abstract static class TemporaryQueueBase implements jakarta.jms.TemporaryQueue {
        private final String name;

        TemporaryQueueBase(String name) {
            this.name = name;
        }

        @Override
        public String getQueueName() {
            return name;
        }
    }

    public static class VendorTemporaryQueue extends TemporaryQueueBase {
        VendorTemporaryQueue(String name) {
            super(name);
        }
    }

    public abstract static class TemporaryTopicBase implements jakarta.jms.TemporaryTopic {
        private final String name;

        TemporaryTopicBase(String name) {
            this.name = name;
        }

        @Override
        public String getTopicName() {
            return name;
        }
    }

    public static class VendorTemporaryTopic extends TemporaryTopicBase {
        VendorTemporaryTopic(String name) {
            super(name);
        }
    }
}
