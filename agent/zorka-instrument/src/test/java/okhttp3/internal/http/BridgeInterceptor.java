package okhttp3.internal.http;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;

/**
 * Test stand-in for OkHttp's {@code BridgeInterceptor}: the network request of one attempt is built from the
 * application's with {@code newBuilder()}, as the first call on it, then {@code build()}.
 */
public final class BridgeInterceptor implements Interceptor {

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request user = chain.request();
        Request.Builder b = user.newBuilder();
        b.header("Host", "svc");
        return chain.proceed(b.build());
    }
}
