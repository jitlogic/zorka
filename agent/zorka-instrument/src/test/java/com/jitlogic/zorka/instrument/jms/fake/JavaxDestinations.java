package com.jitlogic.zorka.instrument.jms.fake;

/**
 * Destinations of the {@code javax.jms} stand-ins: plain ones implement the API interface directly, temporary ones
 * only through a vendor-like superclass (as Artemis' and ActiveMQ Classic's temporary queues do).
 */
public final class JavaxDestinations {

    private JavaxDestinations() {
    }

    public static javax.jms.Queue queue(String name) {
        return new PlainQueue(name);
    }

    public static javax.jms.Topic topic(String name) {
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
        return new javax.jms.Destination() {
        };
    }

    public static class PlainQueue implements javax.jms.Queue {
        private final String name;

        PlainQueue(String name) {
            this.name = name;
        }

        @Override
        public String getQueueName() {
            return name;
        }
    }

    public static class PlainTopic implements javax.jms.Topic {
        private final String name;

        PlainTopic(String name) {
            this.name = name;
        }

        @Override
        public String getTopicName() {
            return name;
        }
    }

    public abstract static class TemporaryQueueBase implements javax.jms.TemporaryQueue {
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

    public abstract static class TemporaryTopicBase implements javax.jms.TemporaryTopic {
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
