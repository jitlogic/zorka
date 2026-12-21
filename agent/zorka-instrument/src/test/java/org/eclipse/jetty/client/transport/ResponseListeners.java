package org.eclipse.jetty.client.transport;

import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.client.Result;

/** Test stand-in for Jetty 12's {@code ResponseListeners}: one listener notified by a static method. */
public class ResponseListeners {

    private final Response.CompleteListener listener;

    public ResponseListeners(Response.CompleteListener listener) {
        this.listener = listener;
    }

    public void notifyComplete(Result result) {
        notifyComplete(listener, result);
    }

    static void notifyComplete(Response.CompleteListener listener, Result result) {
        try {
            listener.onComplete(result);
        } catch (Throwable x) {
            // Jetty logs it
        }
    }
}
