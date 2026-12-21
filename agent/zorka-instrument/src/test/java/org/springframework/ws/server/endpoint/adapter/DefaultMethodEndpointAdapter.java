package org.springframework.ws.server.endpoint.adapter;

import org.springframework.ws.context.MessageContext;
import org.springframework.ws.server.EndpointAdapter;

/**
 * Test fixture under Spring WS's name, instrumented by the agent: {@code invoke} runs the body given (standing in for
 * unmarshalling, the endpoint method and marshalling), then throws the failure given, if any.
 */
public class DefaultMethodEndpointAdapter implements EndpointAdapter {

    private final Runnable body;
    private final Exception failure;

    public DefaultMethodEndpointAdapter(Runnable body, Exception failure) {
        this.body = body;
        this.failure = failure;
    }

    @Override
    public boolean supports(Object endpoint) {
        return true;
    }

    @Override
    public void invoke(MessageContext messageContext, Object endpoint) throws Exception {
        if (body != null) {
            body.run();
        }
        if (failure != null) {
            throw failure;
        }
    }
}
