package org.eclipse.jetty.client.transport;

import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.MutableHttpFields;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Test stand-in for Jetty 12's {@code HttpRequest}: a sync {@code send()} sends through the public
 * {@code send(listener)} with a listener of its own and gives the response it was made with (or, without one, an
 * {@code ExecutionException}).
 */
public class HttpRequest implements Request {
    private final HttpConversation conversation;
    private final String method;
    private final URI uri;
    private final MutableHttpFields headers = new MutableHttpFields();
    private final Response response;
    public final List<Response.CompleteListener> sent = new ArrayList<Response.CompleteListener>();

    public HttpRequest(HttpConversation conversation, String method, String uri, Response response) {
        this.conversation = conversation;
        this.method = method;
        this.uri = URI.create(uri);
        this.response = response;
    }

    @Override
    public String getMethod() {
        return method;
    }

    @Override
    public URI getURI() {
        return uri;
    }

    @Override
    public HttpFields getHeaders() {
        return headers;
    }

    @Override
    public Request headers(Consumer<HttpFields.Mutable> consumer) {
        consumer.accept(headers);
        return this;
    }

    public HttpConversation getConversation() {
        return conversation;
    }

    @Override
    public Response send() throws InterruptedException, ExecutionException {
        send(result -> { });
        if (response == null) {
            throw new ExecutionException(new java.net.ConnectException("refused"));
        }
        return response;
    }

    @Override
    public void send(Response.CompleteListener listener) {
        sent.add(listener);
    }
}
