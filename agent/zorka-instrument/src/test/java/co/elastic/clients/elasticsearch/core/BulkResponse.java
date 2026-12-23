package co.elastic.clients.elasticsearch.core;

import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;

import java.util.ArrayList;
import java.util.List;

/** Test stub under the Java client's name. */
public class BulkResponse {
    private final List<BulkResponseItem> items = new ArrayList<BulkResponseItem>();
    private boolean errors;

    public BulkResponse(int operations, int failed) {
        for (int i = 0; i < operations; i++) {
            items.add(new BulkResponseItem(i < failed ? "version_conflict" : null));
        }
        errors = failed > 0;
    }

    public final boolean errors() {
        return errors;
    }

    public final List<BulkResponseItem> items() {
        return items;
    }
}
