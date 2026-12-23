package org.apache.camel.support;

import org.apache.camel.Endpoint;
import org.apache.camel.Producer;

/** Base of producers; a component's producer names {@code Producer} only through it. */
public abstract class DefaultProducer implements Producer {

    private final Endpoint endpoint;

    protected DefaultProducer(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Override
    public Endpoint getEndpoint() {
        return endpoint;
    }
}
