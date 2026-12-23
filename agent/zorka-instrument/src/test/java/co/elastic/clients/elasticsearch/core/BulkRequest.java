package co.elastic.clients.elasticsearch.core;

import java.util.Collections;
import java.util.List;

/** Test stub under the Java client's name. */
public class BulkRequest {
    private final List<Object> operations;

    public BulkRequest(int operations) {
        this.operations = Collections.nCopies(operations, new Object());
    }

    public final List<Object> operations() {
        return operations;
    }
}
