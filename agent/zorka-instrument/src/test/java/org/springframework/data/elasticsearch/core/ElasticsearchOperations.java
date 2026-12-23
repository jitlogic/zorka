package org.springframework.data.elasticsearch.core;

/** Test stub under Spring Data Elasticsearch's name: a few of the operations. */
public interface ElasticsearchOperations {
    Object save(Object entity);

    Object save(Object entity, String index);

    Object search(Object query);

    Object get(String id);

    Object indexOps(String index);
}
