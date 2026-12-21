package okhttp3;

import java.io.IOException;

/** Test stand-in for OkHttp's {@code Callback}: two methods, so never a lambda. */
public interface Callback {

    void onFailure(Call call, IOException e);

    void onResponse(Call call, Response response) throws IOException;
}
