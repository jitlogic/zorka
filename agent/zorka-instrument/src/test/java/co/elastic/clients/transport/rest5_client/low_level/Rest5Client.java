package co.elastic.clients.transport.rest5_client.low_level;

import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;

import java.io.IOException;

/** Test stub under the low-level client's name: the methods the Probes hook, over the Apache async client. */
public class Rest5Client {

    private final CloseableHttpAsyncClient client = new CloseableHttpAsyncClient();

    public Response performRequest(Request request) throws IOException {
        return performRequest((Object) null, request, (Exception) null);
    }

    private Response performRequest(Object nodes, Request request, Exception previous) throws IOException {
        client.execute(request.getMethod(), request.getEndpoint());
        Wire.Answer a = Wire.answer;
        if (a.failure instanceof IOException) {
            throw (IOException) a.failure;
        }
        if (a.failure != null) {
            throw (RuntimeException) a.failure;
        }
        Response response = new Response(a.status, a.cluster, a.body);
        if (a.status >= 400 && a.responseException) {
            throw new ResponseException(response, request.getEndpoint());
        }
        return response;
    }

    public Cancellable performRequestAsync(Request request, ResponseListener responseListener) {
        FailureTrackingResponseListener tracking = new FailureTrackingResponseListener(responseListener);
        if (Wire.answer.failInCaller) {
            responseListener.onFailure(Wire.answer.failure);
        } else {
            performRequestAsync((Object) null, request, tracking);
        }
        return new Cancellable();
    }

    private void performRequestAsync(Object nodes, Request request, FailureTrackingResponseListener listener) {
        client.execute(request.getMethod(), request.getEndpoint());
        Wire.PENDING.add(() -> {
            Wire.Answer a = Wire.answer;
            if (a.retries > 0) {
                a.retries--;
                performRequestAsync(nodes, request, listener);
                return;
            }
            Response response = new Response(a.status, a.cluster, a.body);
            if (a.failure != null) {
                listener.listener.onFailure(a.failure);
            } else if (a.status >= 400 && a.responseException) {
                listener.listener.onFailure(new ResponseException(response, request.getEndpoint()));
            } else {
                listener.listener.onSuccess(response);
            }
        });
    }

    /** The library's wrapper of the application's listener. */
    private static final class FailureTrackingResponseListener {
        private final ResponseListener listener;

        FailureTrackingResponseListener(ResponseListener listener) {
            this.listener = listener;
        }
    }
}
