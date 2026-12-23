package org.apache.camel.impl.engine;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Exchange;
import org.apache.camel.spi.UnitOfWork;

/**
 * Fake of the processor that wraps a route: gives the exchange a unit of work when it has none, and completes that one
 * (and only that one) when the route has finished, on the finishing thread.
 */
public class CamelInternalProcessor implements AsyncProcessor {

    private final AsyncProcessor route;
    private final boolean mdc;

    public CamelInternalProcessor(AsyncProcessor route, boolean mdc) {
        this.route = route;
        this.mdc = mdc;
    }

    @Override
    public void process(Exchange exchange) {
        process(exchange, doneSync -> { });
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        final UnitOfWork own = exchange.getUnitOfWork() == null
            ? mdc ? new MDCUnitOfWork() : new DefaultUnitOfWork() : null;
        if (own != null) {
            exchange.setUnitOfWork(own);
        }
        return route.process(exchange, doneSync -> {
            if (own != null) {
                own.done(exchange);
            }
            callback.done(doneSync);
        });
    }
}
