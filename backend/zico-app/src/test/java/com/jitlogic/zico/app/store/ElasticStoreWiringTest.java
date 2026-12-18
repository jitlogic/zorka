package com.jitlogic.zico.app.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.store.elastic.ElasticStore;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticContainerSupport;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.ReplayClient;
import com.jitlogic.zico.testkit.ReplayResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * {@code zico.store.type=elastic} over HTTPS, trusting the container CA through a PEM SSL bundle: agent traffic is
 * found by {@link TraceStore#search} after {@code flush()}.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class ElasticStoreWiringTest {

    static final String PREFIX = ElasticContainerSupport.uniquePrefix();

    @DynamicPropertySource
    static void elastic(DynamicPropertyRegistry registry) {
        registry.add("zico.store.type", () -> "elastic");
        registry.add("zico.store.elastic.url",
                () -> "https://" + ElasticContainerSupport.container().getHttpHostAddress());
        registry.add("zico.store.elastic.username", () -> ElasticContainerSupport.USERNAME);
        registry.add("zico.store.elastic.password", () -> ElasticContainerSupport.PASSWORD);
        registry.add("zico.store.elastic.index-prefix", () -> PREFIX);
        registry.add("spring.ssl.bundle.pem.es.truststore.certificate", () -> "file:" + caCertFile());
        registry.add("zico.store.elastic.ssl-bundle", () -> "es");
    }

    private static Path caCertFile() {
        try {
            Path f = Files.createTempFile("zico-es-ca", ".crt");
            f.toFile().deleteOnExit();
            Files.writeString(f, ElasticContainerSupport.caCertPem());
            return f;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void deleteIndexes() {
        ElasticClient client = ElasticContainerSupport.client();
        client.catIndices(PREFIX + "-spans-*").forEach(i -> client.deleteIndex(i.name()));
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
    }
}
