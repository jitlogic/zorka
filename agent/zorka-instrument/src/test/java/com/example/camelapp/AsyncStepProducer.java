package com.example.camelapp;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultAsyncProducer;

/** Async component producer: runs {@code target} (a {@code direct:} route) when it has one, else calls back at once. */
public class AsyncStepProducer extends DefaultAsyncProducer {

    private final AsyncProcessor target;
    private final Exception failure;

    public AsyncStepProducer(Endpoint endpoint, AsyncProcessor target, Exception failure) {
        super(endpoint);
        this.target = target;
        this.failure = failure;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        if (failure != null) {
            exchange.setException(failure);
        }
        if (target != null) {
            return target.process(exchange, callback);
        }
        callback.done(true);
        return true;
    }
}
