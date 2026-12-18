package com.jitlogic.zico.app.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.store.elastic.ElasticStore;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.FakeElastic;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.ReplayClient;
import com.jitlogic.zico.testkit.ReplayResult;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;

/**
 * {@code zico.store.type=elastic} on an in-memory {@link FakeElastic}: agent traffic is found by
 * {@link TraceStore#search} after {@code flush()}. The fast counterpart of {@link ElasticStoreWiringTest}, minus its
 * HTTPS and SSL bundle (the {@code elastic.invalid} URL is never contacted: the primary client uses the fake).
 */
@ExtendWith(ElasticStoreFakeWiringTest.NoUnsupportedRequestsAfterShutdown.class)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zico.store.type=elastic", "zico.store.elastic.url=http://elastic.invalid:9200"})
@DirtiesContext
class ElasticStoreFakeWiringTest {

    static final FakeElastic FAKE = new FakeElastic();

    /** {@code StoreWiring.elasticClient} has no {@code @ConditionalOnMissingBean}: this one wins as {@code @Primary}. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FakeClient {
        @Bean
        @Primary
        ElasticClient fakeElasticClient() {
            return FAKE.client();
        }
    }

    /**
     * Checks the fake after Spring has closed the context (writer drain, rotation shutdown), so that requests sent at
     * shutdown are checked too. JUnit runs {@code afterAll} callbacks in reverse registration order, and this
     * extension is registered before {@code SpringExtension} (see the annotation order on the class), so it runs after
     * Spring's {@code afterAll}, where the {@code @DirtiesContext} class mode closes the context. An {@code @AfterAll}
     * method would run before both.
     */
    static class NoUnsupportedRequestsAfterShutdown implements AfterAllCallback {
        @Override
        public void afterAll(ExtensionContext ctx) {
            FAKE.assertNoUnsupportedRequests();
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    TraceStore store;

    @Test
    void traces1ReplayIsFoundBySearch() throws Exception {
        assertThat(store).isInstanceOf(ElasticStore.class);

        List<ReplayResult> results = new ReplayClient(URI.create("http://localhost:" + port))
                .replay(Fixtures.traces1());
        assertThat(results).extracting(ReplayResult::status).containsExactly(202, 202);
        ((ElasticStore) store).flush();

        List<Span> found = store.search(SpanQuery.builder().traceId(Fixtures.TRACES1_TRACE_ID).build()).spans();
        assertThat(found).hasSize(1);
        assertThat(found.get(0).method()).isEqualTo("executeQuery");
        assertThat(FAKE.requests()).contains("POST /_bulk");
    }
}
