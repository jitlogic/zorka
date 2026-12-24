package org.neo4j.driver.internal.handlers;

import org.neo4j.driver.internal.spi.Connection;

import java.util.Map;

/** Test stub: the handler of every run of generation A, which does not know its query. */
public class RunResponseHandler {

    private final Connection connection;

    public RunResponseHandler(Connection connection) {
        this.connection = connection;
    }

    public void onSuccess(Map<String, Object> metadata) {
    }

    public void onFailure(Throwable error) {
    }
}
