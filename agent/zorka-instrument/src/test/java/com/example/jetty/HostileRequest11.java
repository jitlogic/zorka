package com.example.jetty;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.eclipse.jetty.client.api.Response;
import org.eclipse.jetty.http.HttpFields;

import java.net.URI;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * A Jetty 11 request whose getters (read only by the agent) throw; {@code send} methods of its own, so that they are
 * instrumented with this class.
 */
public class HostileRequest11 extends org.eclipse.jetty.client.HttpRequest {

    public HostileRequest11(Response response) {
        super(new org.eclipse.jetty.client.HttpConversation(), "GET", "http://svc/a", response);
    }

    @Override
    public String getMethod() {
        throw new InjectedFault("HostileRequest11.getMethod");
    }

    @Override
    public URI getURI() {
        throw new InjectedFault("HostileRequest11.getURI");
    }

    @Override
    public HttpFields getHeaders() {
        throw new InjectedFault("HostileRequest11.getHeaders");
    }

    @Override
    public org.eclipse.jetty.client.api.Request headers(Consumer<HttpFields.Mutable> consumer) {
        throw new InjectedFault("HostileRequest11.headers");
    }

    @Override
    public org.eclipse.jetty.client.HttpConversation getConversation() {
        throw new InjectedFault("HostileRequest11.getConversation");
    }

    @Override
    public Response send() throws InterruptedException, ExecutionException {
        return super.send();
    }

    @Override
    public void send(Response.CompleteListener listener) {
        super.send(listener);
    }
}
