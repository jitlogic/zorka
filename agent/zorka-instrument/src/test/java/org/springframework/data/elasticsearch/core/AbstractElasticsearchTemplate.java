package org.springframework.data.elasticsearch.core;

/** Test stub: {@code save(entity)} calls {@code save(entity, index)}, as the library's overloads do. */
public abstract class AbstractElasticsearchTemplate implements ElasticsearchOperations {
    @Override
    public Object save(Object entity) {
        return save(entity, "idx");
    }

    @Override
    public Object indexOps(String index) {
        return run("es/indices.exists", "HEAD", "/" + index);
    }

    protected abstract Object run(String endpointId, String method, String path);
}
