package okhttp3;

import java.io.IOException;

/** Test stand-in for OkHttp's {@code Call} (the members the {@code http/okhttp} Probes use). */
public interface Call {

    Request request();

    Response execute() throws IOException;

    void enqueue(Callback callback);
}
