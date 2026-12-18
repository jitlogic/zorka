package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.TraceStoreContractTest;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticContainerSupport;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The Elasticsearch Store gives the memory Store's results (Elasticsearch 9.x in Testcontainers). */
@Testcontainers(disabledWithoutDocker = true)
class ElasticStoreContractTest extends TraceStoreContractTest {

    static final String PREFIX = ElasticContainerSupport.uniquePrefix();

    @Override
    protected TraceStore createStore(Path tempDir) {
        ElasticStore store = new ElasticStore(ElasticContainerSupport.client(), new ElasticStoreConfig(PREFIX, 1, 0,
                1L << 30, 16, 500, Duration.ofSeconds(1), 10_000, 1000, Duration.ofMinutes(10)));
        store.start();
        return store;
    }

    @Override
    protected TraceStore afterIngest(TraceStore written) {
        ((ElasticStore) written).flush();
        return written;
    }

    @AfterAll
    void deleteIndexes() {
        ElasticClient client = ElasticContainerSupport.client();
        client.catIndices(PREFIX + "-spans-*").forEach(i -> client.deleteIndex(i.name()));
    }
}
