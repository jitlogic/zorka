package org.apache.camel.impl.engine;

import org.apache.camel.Exchange;

/** Its {@code done} runs the one of the superclass: two hooked calls for one exchange. */
public class MDCUnitOfWork extends DefaultUnitOfWork {

    @Override
    public void done(Exchange exchange) {
        super.done(exchange);
    }
}
