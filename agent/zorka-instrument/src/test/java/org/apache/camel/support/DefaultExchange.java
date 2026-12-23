package org.apache.camel.support;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.UnitOfWork;

public class DefaultExchange implements Exchange {

    private final CamelContext context;
    private final Message in = new DefaultMessage();
    private volatile Exception exception;
    private UnitOfWork unitOfWork;

    public DefaultExchange(CamelContext context) {
        this.context = context;
    }

    @Override
    public Message getIn() {
        return in;
    }

    @Override
    public <T> T getIn(Class<T> type) {
        return type.cast(in);
    }

    @Override
    public Exception getException() {
        return exception;
    }

    @Override
    public <T> T getException(Class<T> type) {
        return type.isInstance(exception) ? type.cast(exception) : null;
    }

    @Override
    public void setException(Throwable t) {
        exception = t == null || t instanceof Exception ? (Exception) t : new RuntimeException(t);
    }

    @Override
    public CamelContext getContext() {
        return context;
    }

    @Override
    public UnitOfWork getUnitOfWork() {
        return unitOfWork;
    }

    @Override
    public void setUnitOfWork(UnitOfWork unitOfWork) {
        this.unitOfWork = unitOfWork;
    }
}
