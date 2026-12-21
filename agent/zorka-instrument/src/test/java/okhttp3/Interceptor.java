package okhttp3;

import java.io.IOException;

/** Test stand-in for OkHttp's {@code Interceptor} and its {@code Chain}. */
public interface Interceptor {

    Response intercept(Chain chain) throws IOException;

    /** {@code Interceptor.Chain}. */
    interface Chain {
        Request request();

        Call call();

        Response proceed(Request request) throws IOException;
    }
}
