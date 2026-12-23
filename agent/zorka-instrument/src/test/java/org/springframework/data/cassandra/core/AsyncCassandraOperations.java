package org.springframework.data.cassandra.core;

import java.util.concurrent.CompletableFuture;

/** Test stub named as Spring Data Cassandra's async template interface. */
public interface AsyncCassandraOperations {
    <T> CompletableFuture<T> insert(T entity);
}
