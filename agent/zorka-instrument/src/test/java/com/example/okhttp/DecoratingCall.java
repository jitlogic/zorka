package com.example.okhttp;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;

/**
 * An application's {@code Call} decorating OkHttp's (as a tracing or metrics {@code Call.Factory} does): every
 * method delegates; the callback is handed on as it is, so OkHttp notifies it with its own {@code RealCall}.
 */
public class DecoratingCall implements Call {
    private final Call delegate;

    public DecoratingCall(Call delegate) {
        this.delegate = delegate;
    }

    @Override
    public Request request() {
        return delegate.request();
    }

    @Override
    public Response execute() throws IOException {
        return delegate.execute();
    }

    @Override
    public void enqueue(Callback callback) {
        delegate.enqueue(callback);
    }
}
