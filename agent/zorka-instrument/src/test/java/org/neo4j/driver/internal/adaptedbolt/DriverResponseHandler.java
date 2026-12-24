package org.neo4j.driver.internal.adaptedbolt;

/** Test stub: the RUN outcome of generation B (the real summary is a {@code RunSummary}). */
public interface DriverResponseHandler {

    void onRunSummary(Object summary);

    void onError(Throwable throwable);

    void onIgnored();
}
