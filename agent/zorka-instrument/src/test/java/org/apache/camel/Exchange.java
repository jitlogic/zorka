package org.apache.camel;

import org.apache.camel.spi.UnitOfWork;

public interface Exchange {
    Message getIn();

    <T> T getIn(Class<T> type);

    Exception getException();

    <T> T getException(Class<T> type);

    void setException(Throwable t);

    CamelContext getContext();

    UnitOfWork getUnitOfWork();

    void setUnitOfWork(UnitOfWork unitOfWork);
}
