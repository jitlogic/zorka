package co.elastic.clients.elasticsearch._types;

/** Test stub under the Java client's name: {@code status()}; the message quotes the reason, as the library's does. */
public class ElasticsearchException extends RuntimeException {
    private final int status;

    public ElasticsearchException(String endpointId, int status) {
        super("[" + endpointId + "] failed: [parsing_exception] unknown field [secret-query]");
        this.status = status;
    }

    public int status() {
        return status;
    }
}
