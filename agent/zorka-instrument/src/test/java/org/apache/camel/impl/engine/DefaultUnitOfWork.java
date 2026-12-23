package org.apache.camel.impl.engine;

import org.apache.camel.Exchange;
import org.apache.camel.spi.UnitOfWork;

public class DefaultUnitOfWork implements UnitOfWork {

    @Override
    public void done(Exchange exchange) {
        // Camel runs the synchronizations here
    }
}
