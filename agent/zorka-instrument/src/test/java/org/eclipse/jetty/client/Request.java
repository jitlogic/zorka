package org.eclipse.jetty.client;

import org.eclipse.jetty.http.HttpFields;

import java.net.URI;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Test stand-in for Jetty 12's {@code org.eclipse.jetty.client.Request}. */
public interface Request {

    String getMethod();

    URI getURI();

    HttpFields getHeaders();

    Request headers(Consumer<HttpFields.Mutable> consumer);

    Response send() throws InterruptedException, ExecutionException;

    void send(Response.CompleteListener listener);
}
