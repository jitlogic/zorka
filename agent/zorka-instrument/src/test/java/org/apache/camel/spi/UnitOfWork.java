package org.apache.camel.spi;

import org.apache.camel.Exchange;

public interface UnitOfWork {
    void done(Exchange exchange);
}
