package org.eclipse.jetty.client;

import org.eclipse.jetty.client.api.Response;
import org.eclipse.jetty.client.api.Result;

import java.util.List;

/**
 * Test stand-in for Jetty 11's {@code ResponseNotifier}: the public {@code notifyComplete(List, Result)} notifies each
 * listener through the private {@code notifyComplete(CompleteListener, Result)}.
 */
public class ResponseNotifier {

    public void notifyComplete(List<Response.CompleteListener> listeners, Result result) {
        for (Response.CompleteListener l : listeners) {
            notifyComplete(l, result);
        }
    }

    private void notifyComplete(Response.CompleteListener listener, Result result) {
        try {
            listener.onComplete(result);
        } catch (Throwable x) {
            // Jetty logs it
        }
    }
}
