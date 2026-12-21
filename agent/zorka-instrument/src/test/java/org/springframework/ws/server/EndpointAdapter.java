package org.springframework.ws.server;

import org.springframework.ws.context.MessageContext;

/** Test fixture under Spring WS's name ({@code SPRING_WS_ENDPOINT} hooks {@code invoke} of its implementations). */
public interface EndpointAdapter {

    boolean supports(Object endpoint);

    void invoke(MessageContext messageContext, Object endpoint) throws Exception;
}
