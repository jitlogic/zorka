package org.eclipse.jetty.client.api;

import org.eclipse.jetty.http.HttpVersion;

/** Test stand-in for Jetty 11's {@code org.eclipse.jetty.client.api.Response} and its {@code CompleteListener}. */
public interface Response {

    int getStatus();

    HttpVersion getVersion();

    /** {@code Response.CompleteListener}: functional, so often a lambda. */
    interface CompleteListener {
        void onComplete(Result result);
    }
}
