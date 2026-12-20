package com.jitlogic.zorka.instrument.jms.fake;

/** Stands in for a {@code MessageProducer} bound to a destination: {@code getDestination()}. */
public class FakeMessageProducer {

    private final Object destination;

    public FakeMessageProducer(Object destination) {
        this.destination = destination;
    }

    public Object getDestination() {
        return destination;
    }
}
