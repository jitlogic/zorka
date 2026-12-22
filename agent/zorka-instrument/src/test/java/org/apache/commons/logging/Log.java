package org.apache.commons.logging;

/** Test stub under commons-logging's name: the members {@code ExceptionWebSocketHandlerDecorator} uses. */
public interface Log {

    boolean isErrorEnabled();

    void error(Object message, Throwable t);
}
