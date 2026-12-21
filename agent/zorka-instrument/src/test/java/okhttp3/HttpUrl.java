package okhttp3;

/** Test stand-in for OkHttp's {@code HttpUrl}: {@code toString()} is the full URL. */
public final class HttpUrl {
    private final String url;

    public HttpUrl(String url) {
        this.url = url;
    }

    @Override
    public String toString() {
        return url;
    }
}
