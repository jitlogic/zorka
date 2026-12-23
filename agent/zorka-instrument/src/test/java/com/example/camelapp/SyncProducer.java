package com.example.camelapp;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultProducer;

/** Component producer with only a sync call; throws {@code failure} when it has one. */
public class SyncProducer extends DefaultProducer {

    private final Exception failure;

    public SyncProducer(Endpoint endpoint, Exception failure) {
        super(endpoint);
        this.failure = failure;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        if (failure != null) {
            throw failure;
        }
    }
}
