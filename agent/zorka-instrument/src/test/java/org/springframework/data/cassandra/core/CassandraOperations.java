package org.springframework.data.cassandra.core;

/** Test stub named as Spring Data Cassandra's template interface. */
public interface CassandraOperations {
    <T> T insert(T entity);

    Object getConverter();
}
