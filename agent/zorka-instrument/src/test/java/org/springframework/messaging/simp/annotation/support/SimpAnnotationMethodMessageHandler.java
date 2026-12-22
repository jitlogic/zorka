package org.springframework.messaging.simp.annotation.support;

import org.springframework.messaging.Message;
import org.springframework.messaging.handler.HandlerMethod;
import org.springframework.messaging.handler.invocation.AbstractMethodMessageHandler;
import org.springframework.messaging.simp.SimpMessageMappingInfo;

/**
 * Test stub under Spring's name: the typed {@code handleMatch} override (the compiler adds the bridge
 * {@code handleMatch(Object, …)}, as in Spring's class).
 */
public class SimpAnnotationMethodMessageHandler extends AbstractMethodMessageHandler<SimpMessageMappingInfo> {

    @Override
    protected void handleMatch(SimpMessageMappingInfo mapping, HandlerMethod handlerMethod, String lookupDestination,
                               Message<?> message) {
        super.handleMatch(mapping, handlerMethod, lookupDestination, message);
    }
}
