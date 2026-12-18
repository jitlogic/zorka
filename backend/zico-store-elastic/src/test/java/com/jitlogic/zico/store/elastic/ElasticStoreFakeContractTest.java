package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.TraceStoreContractTest;
import com.jitlogic.zico.store.elastic.client.FakeElastic;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;

/** {@link ElasticStoreContractTest} on {@link FakeElastic}: the Elasticsearch Store gives the memory Store's results. */
class ElasticStoreFakeContractTest extends TraceStoreContractTest {

    static final FakeElastic FAKE = new FakeElastic();

    @Override
    protected TraceStore createStore(Path tempDir) {
        ElasticStore store = new ElasticStore(FAKE.client(), new ElasticStoreConfig("t", 1, 0, 1L << 30, 16, 500,
                Duration.ofSeconds(1), 10_000, 1000, Duration.ofMinutes(10)));
        store.start();
        return store;
    }

    @Override
    protected TraceStore afterIngest(TraceStore written) {
        ((ElasticStore) written).flush();
        return written;
    }

    /** After the Store is closed (its last requests included), the fake must have seen nothing unsupported. */
    @Override
    @AfterAll
    public void cleanUp() throws IOException {
        super.cleanUp();
        FAKE.assertNoUnsupportedRequests();
    }
}
