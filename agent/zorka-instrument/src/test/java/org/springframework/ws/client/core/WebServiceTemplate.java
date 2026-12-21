package org.springframework.ws.client.core;

import org.springframework.http.client.ClientHttpRequest;

import java.io.IOException;

/**
 * Test fixture under Spring WS's name, instrumented by the agent, with the call flow of the real template:
 * {@code marshalSendAndReceive} and the boolean {@code sendAndReceive} funnel into
 * {@code sendAndReceive(String, WebServiceMessageCallback, WebServiceMessageExtractor)}, which throws the failure
 * given, if any, else executes the wire request given (a Spring {@code ClientHttpRequest}, standing in for the
 * message sender's connection) and returns its response. The URI is not used by the fixture.
 */
public class WebServiceTemplate {

    private final ClientHttpRequest wire;
    private final RuntimeException failure;

    public WebServiceTemplate(Object wire, RuntimeException failure) {
        this.wire = (ClientHttpRequest) wire;
        this.failure = failure;
    }

    public Object marshalSendAndReceive(String uri, Object requestPayload, WebServiceMessageCallback requestCallback) {
        return sendAndReceive(uri, requestCallback, (WebServiceMessageExtractor<Object>) null);
    }

    public boolean sendAndReceive(String uri, WebServiceMessageCallback requestCallback,
                                  WebServiceMessageCallback responseCallback) {
        sendAndReceive(uri, requestCallback, (WebServiceMessageExtractor<Object>) null);
        return true;
    }

    public <T> T sendAndReceive(String uri, WebServiceMessageCallback requestCallback,
                                WebServiceMessageExtractor<T> responseExtractor) {
        if (failure != null) {
            throw failure;
        }
        try {
            @SuppressWarnings("unchecked")
            T response = (T) wire.execute();
            return response;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
