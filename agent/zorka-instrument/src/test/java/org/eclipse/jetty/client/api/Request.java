package org.eclipse.jetty.client.api;

import org.eclipse.jetty.http.HttpFields;

import java.net.URI;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Test stand-in for Jetty 11's {@code org.eclipse.jetty.client.api.Request}. */
public interface Request {

    String getMethod();

    URI getURI();

    HttpFields getHeaders();

    Request headers(Consumer<HttpFields.Mutable> consumer);

    Response send() throws InterruptedException, ExecutionException;

    void send(Response.CompleteListener listener);
}
