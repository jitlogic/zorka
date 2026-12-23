package com.example.camelapp;

import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.support.DefaultProducer;

/** Sends through another producer (as an intercepted send does), with an endpoint of its own. */
public class WrappingProducer extends DefaultProducer {

    private final Producer inner;

    public WrappingProducer(Producer inner) {
        super(inner.getEndpoint());
        this.inner = inner;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        inner.process(exchange);
    }
}
