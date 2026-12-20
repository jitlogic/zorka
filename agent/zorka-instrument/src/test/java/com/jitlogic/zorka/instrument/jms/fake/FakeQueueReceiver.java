package com.jitlogic.zorka.instrument.jms.fake;

/**
 * A consumer shaped like Artemis' {@code ActiveMQMessageConsumer} ({@code QueueReceiver}): {@code getQueue()} returns
 * the destination it was created on.
 */
public class FakeQueueReceiver {

    private final Object queue;

    public FakeQueueReceiver(Object queue) {
        this.queue = queue;
    }

    public Object getQueue() {
        return queue;
    }
}
