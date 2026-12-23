package org.springframework.data.cassandra.core.cql;

import java.util.concurrent.CompletableFuture;

/** Test stub named as Spring Data Cassandra's async CQL template interface. */
public interface AsyncCqlOperations {
    CompletableFuture<Boolean> execute(String cql);
}
