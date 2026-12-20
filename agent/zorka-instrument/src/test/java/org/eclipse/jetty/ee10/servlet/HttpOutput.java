package org.eclipse.jetty.ee10.servlet;

import java.io.IOException;

/** Test stub under Jetty 12's name ({@code JETTY12_ASYNC_ABORT} hooks {@code write} and {@code flush}). */
public class HttpOutput {

    private final Object _servletChannel;
    private IOException failure;

    public HttpOutput(Object channel) {
        this._servletChannel = channel;
    }

    /** The next write fails with {@code failure}. */
    public void failWith(IOException failure) {
        this.failure = failure;
    }

    public void write(byte[] b, int off, int len) throws IOException {
        if (failure != null) {
            throw failure;
        }
    }

    public void flush() throws IOException {
        write(new byte[0], 0, 0);
    }
}
