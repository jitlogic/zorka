package okhttp3.internal.connection;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;

/**
 * Test stand-in for OkHttp's {@code RealCall}: {@code execute()} gives the response it was made with or throws its
 * failure; {@code enqueue} calls the callback on the caller's thread with either. Made with a bridge interceptor,
 * {@code execute()} first runs two attempts through it (the first one retried; {@code chain.call()} is this call).
 */
public class RealCall implements Call {
    private final Request request;
    private final Response response;
    private final IOException failure;
    private final Interceptor bridge;

    public RealCall(Request request, Response response, IOException failure) {
        this(request, response, failure, null);
    }

    public RealCall(Request request, Response response, IOException failure, Interceptor bridge) {
        this.request = request;
        this.response = response;
        this.failure = failure;
        this.bridge = bridge;
    }

    @Override
    public Request request() {
        return request;
    }

    @Override
    public Response execute() throws IOException {
        if (failure != null) {
            throw failure;
        }
        if (bridge != null) {
            for (int i = 0; i < 2; i++) {
                bridge.intercept(new AttemptChain(this, request, response));
            }
        }
        return response;
    }

    @Override
    public void enqueue(Callback callback) {
        if (failure != null) {
            callback.onFailure(this, failure);
        } else {
            try {
                callback.onResponse(this, response);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** The chain of one attempt: {@code call()} is the call; {@code proceed} answers with the call's response. */
    public static final class AttemptChain implements Interceptor.Chain {
        private final Call call;
        private final Request request;
        private final Response response;

        public AttemptChain(Call call, Request request, Response response) {
            this.call = call;
            this.request = request;
            this.response = response;
        }

        @Override
        public Request request() {
            return request;
        }

        @Override
        public Call call() {
            return call;
        }

        @Override
        public Response proceed(Request r) {
            return response;
        }
    }
}
