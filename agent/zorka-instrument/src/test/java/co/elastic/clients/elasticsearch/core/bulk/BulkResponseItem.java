package co.elastic.clients.elasticsearch.core.bulk;

/** Test stub under the Java client's name. */
public class BulkResponseItem {
    private final Object error;

    public BulkResponseItem(Object error) {
        this.error = error;
    }

    public final Object error() {
        return error;
    }
}
