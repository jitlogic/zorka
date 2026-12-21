package okhttp3;

/** Test stand-in for OkHttp's immutable {@code Request} and its {@code Builder} (private field {@code headers}). */
public class Request {
    private final String method;
    private final HttpUrl url;
    private final Headers headers;

    Request(Builder b) {
        this.method = b.method;
        this.url = b.url;
        this.headers = b.headers.build();
    }

    public Request(String method, String url, String... headers) {
        this.method = method;
        this.url = new HttpUrl(url);
        Headers.Builder hb = new Headers.Builder();
        for (int i = 0; i + 1 < headers.length; i += 2) {
            hb.set(headers[i], headers[i + 1]);
        }
        this.headers = hb.build();
    }

    public String method() {
        return method;
    }

    public HttpUrl url() {
        return url;
    }

    public String header(String name) {
        return headers.get(name);
    }

    public Headers headers() {
        return headers;
    }

    public Builder newBuilder() {
        return new Builder(this);
    }

    /** {@code Request.Builder}. */
    public static class Builder {
        private String method;
        private HttpUrl url;
        private Headers.Builder headers = new Headers.Builder();

        public Builder() {
        }

        Builder(Request r) {
            this.method = r.method;
            this.url = r.url;
            this.headers.namesAndValues.addAll(r.headers.namesAndValues);
        }

        public Builder header(String name, String value) {
            headers.set(name, value);
            return this;
        }

        public Request build() {
            return new Request(this);
        }
    }
}
