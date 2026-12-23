package org.apache.camel.support;

import org.apache.camel.AsyncProducer;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;

/** The sync call delegates to the async one, as in Camel. */
public abstract class DefaultAsyncProducer extends DefaultProducer implements AsyncProducer {

    protected DefaultAsyncProducer(Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        process(exchange, doneSync -> { });
    }
}
