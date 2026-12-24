package org.neo4j.driver.internal.cursor;

import org.neo4j.driver.Query;
import org.neo4j.driver.internal.adaptedbolt.DriverBoltConnection;
import org.neo4j.driver.internal.adaptedbolt.DriverResponseHandler;

/** Test stub: the handler of sync and async runs of generation B. */
public class ResultCursorImpl implements DriverResponseHandler {

    private final DriverBoltConnection boltConnection;
    private final Query query;

    public ResultCursorImpl(DriverBoltConnection boltConnection, Query query) {
        this.boltConnection = boltConnection;
        this.query = query;
    }

    @Override
    public void onRunSummary(Object summary) {
    }

    @Override
    public synchronized void onError(Throwable throwable) {
    }

    /** As the driver: an ignored run is reported to {@code onError} too. */
    @Override
    public void onIgnored() {
        onError(new IllegalStateException("ignored"));
    }
}
