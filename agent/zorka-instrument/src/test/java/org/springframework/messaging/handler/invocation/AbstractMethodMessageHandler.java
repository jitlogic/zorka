package org.springframework.messaging.handler.invocation;

import org.springframework.messaging.Message;
import org.springframework.messaging.handler.HandlerMethod;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/**
 * Test stub under Spring's name: invokes the matched handler method in {@link #handleMatch}; an exception it throws
 * goes to {@link #processHandlerMethodException} and is not rethrown, as Spring does.
 */
public abstract class AbstractMethodMessageHandler<T> {

    /** Exceptions handed to {@link #processHandlerMethodException}, for the tests. */
    public final List<Exception> handled = new ArrayList<Exception>();

    /** Dispatch of one message to the mapping found for it. */
    public void handleMessage(T mapping, HandlerMethod handlerMethod, Message<?> message) {
        handleMatch(mapping, handlerMethod, (String) message.getHeaders().get("simpDestination"), message);
    }

    protected void handleMatch(T mapping, HandlerMethod handlerMethod, String lookupDestination, Message<?> message) {
        try {
            handlerMethod.getMethod().invoke(handlerMethod.getBean(), message.getPayload());
        } catch (InvocationTargetException ex) {
            Throwable t = ex.getTargetException();
            processHandlerMethodException(handlerMethod, t instanceof Exception ? (Exception) t
                : new IllegalStateException(t), message);
        } catch (Exception ex) {
            processHandlerMethodException(handlerMethod, ex, message);
        }
    }

    protected void processHandlerMethodException(HandlerMethod handlerMethod, Exception exception,
                                                 Message<?> message) {
        handled.add(exception);
    }
}
