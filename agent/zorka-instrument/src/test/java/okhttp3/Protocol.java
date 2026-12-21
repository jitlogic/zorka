package okhttp3;

/** Test stand-in for OkHttp's {@code Protocol}: {@code toString()} is the ALPN id. */
public enum Protocol {
    HTTP_1_0("http/1.0"), HTTP_1_1("http/1.1"), HTTP_2("h2"), H2_PRIOR_KNOWLEDGE("h2_prior_knowledge"), QUIC("quic");

    private final String id;

    Protocol(String id) {
        this.id = id;
    }

    @Override
    public String toString() {
        return id;
    }
}
