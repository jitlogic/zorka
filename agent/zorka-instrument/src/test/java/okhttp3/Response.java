package okhttp3;

/** Test stand-in for OkHttp's {@code Response}. */
public class Response {
    private final Request request;
    private final int code;
    private final Protocol protocol;

    public Response(Request request, int code, Protocol protocol) {
        this.request = request;
        this.code = code;
        this.protocol = protocol;
    }

    public Request request() {
        return request;
    }

    public int code() {
        return code;
    }

    public Protocol protocol() {
        return protocol;
    }
}
