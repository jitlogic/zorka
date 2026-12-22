package okhttp3;

import java.io.IOException;

/**
 * Test stand-in for OkHttp 4.0–4.3's {@code RealCall}, still in package {@code okhttp3} (it moved to
 * {@code okhttp3.internal.connection} in 4.4.0): made with a bridge interceptor, {@code execute()} and {@code enqueue}
 * first run two attempts through it (the first one retried; {@code chain.call()} is this call), then give the
 * response, {@code enqueue} to the callback on the caller's thread.
 */
public final class RealCall implements Call {
    private final Request request;
    private final Response response;
    private final Interceptor bridge;

    public RealCall(Request request, Response response, Interceptor bridge) {
        this.request = request;
        this.response = response;
        this.bridge = bridge;
    }

    @Override
    public Request request() {
        return request;
    }

    @Override
    public Response execute() throws IOException {
        attempts();
        return response;
    }

    @Override
    public void enqueue(Callback callback) {
        try {
            attempts();
            callback.onResponse(this, response);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void attempts() throws IOException {
        for (int i = 0; i < 2; i++) {
            bridge.intercept(new okhttp3.internal.connection.RealCall.AttemptChain(this, request, response));
        }
    }
}
