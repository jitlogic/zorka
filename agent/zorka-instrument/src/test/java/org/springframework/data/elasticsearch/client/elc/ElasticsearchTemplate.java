package org.springframework.data.elasticsearch.client.elc;

import co.elastic.clients.fixture.EsFixture;
import co.elastic.clients.transport.Transport;
import org.springframework.data.elasticsearch.core.AbstractElasticsearchTemplate;

/** Test stub under Spring Data Elasticsearch's name, over the fake transport. */
public class ElasticsearchTemplate extends AbstractElasticsearchTemplate {
    private final Transport transport;

    public ElasticsearchTemplate(Transport transport) {
        this.transport = transport;
    }

    @Override
    public Object save(Object entity, String index) {
        return run("es/index", "PUT", "/" + index + "/_doc/secret-id");
    }

    @Override
    public Object search(Object query) {
        return run("es/search", "POST", "/idx/_search");
    }

    @Override
    public Object get(String id) {
        return run("es/get", "GET", "/idx/_doc/" + id);
    }

    @Override
    protected Object run(String endpointId, String method, String path) {
        return EsFixture.typed(transport, endpointId, method, path, null);
    }
}
