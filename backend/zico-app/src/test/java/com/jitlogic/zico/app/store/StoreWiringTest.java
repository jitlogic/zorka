package com.jitlogic.zico.app.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.store.files.Compression;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.files.FilesStore;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.unit.DataSize;

class StoreWiringTest {

    private static final long MB = 1024L * 1024;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(StoreWiring.class);

    @Test
    void defaultIsAMemoryStoreOf256MbWithAgentSessionsAndAClock() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(TraceStore.class)).isInstanceOf(MemoryStore.class);
            assertThat(ctx.getBean(TraceStore.class).status().maxBytes()).isEqualTo(256 * MB);
            assertThat(ctx).hasSingleBean(AgentSessions.class).hasSingleBean(Clock.class);
        });
    }

    @Test
    void elasticTypeFailsStartupWhenElasticsearchIsUnreachable() {
        runner.withPropertyValues("zico.store.type=elastic", "zico.store.elastic.url=http://127.0.0.1:1",
                "zico.store.elastic.connect-timeout=1s").run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(messages(ctx.getStartupFailure())).contains("Elasticsearch is not reachable");
                });
    }

    @Test
    void elasticSettingsHaveTheirDefaults() {
        runner.run(ctx -> {
            ZicoStoreProperties.Elastic e = ctx.getBean(ZicoStoreProperties.class).getElastic();
            assertThat(e.getUrl()).isEqualTo(URI.create("http://localhost:9200"));
            assertThat(e.getUsername()).isNull();
            assertThat(e.getPassword()).isNull();
            assertThat(e.getApiKey()).isNull();
            assertThat(e.getSslBundle()).isNull();
            assertThat(e.isInsecure()).isFalse();
            assertThat(e.getConnectTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(e.getReadTimeout()).isEqualTo(Duration.ofSeconds(30));
            assertThat(e.getIndexPrefix()).isEqualTo("zico");
            assertThat(e.getShards()).isEqualTo(1);
            assertThat(e.getReplicas()).isZero();
            assertThat(e.getIndexSize()).isEqualTo(DataSize.ofGigabytes(16));
            assertThat(e.getIndexCount()).isEqualTo(16);
            assertThat(e.getBatchSize()).isEqualTo(500);
            assertThat(e.getFlushInterval()).isEqualTo(Duration.ofSeconds(1));
            assertThat(e.getQueueSize()).isEqualTo(10_000);
            assertThat(e.getTermsSize()).isEqualTo(1000);
            assertThat(e.getRotationCheckInterval()).isEqualTo(Duration.ofSeconds(30));
        });
    }

    @Test
    void elasticSettingsBind() {
        runner.withPropertyValues("zico.store.elastic.url=https://es:9243", "zico.store.elastic.username=u",
                "zico.store.elastic.password=p", "zico.store.elastic.api-key=k", "zico.store.elastic.ssl-bundle=b",
                "zico.store.elastic.insecure=true", "zico.store.elastic.connect-timeout=2s",
                "zico.store.elastic.read-timeout=1m", "zico.store.elastic.index-prefix=traces",
                "zico.store.elastic.shards=3", "zico.store.elastic.replicas=2", "zico.store.elastic.index-size=1GB",
                "zico.store.elastic.index-count=4", "zico.store.elastic.batch-size=100",
                "zico.store.elastic.flush-interval=500ms", "zico.store.elastic.queue-size=50",
                "zico.store.elastic.terms-size=20", "zico.store.elastic.rotation-check-interval=1m").run(ctx -> {
                    ZicoStoreProperties.Elastic e = ctx.getBean(ZicoStoreProperties.class).getElastic();
                    assertThat(e.getUrl()).isEqualTo(URI.create("https://es:9243"));
                    assertThat(e.getUsername()).isEqualTo("u");
                    assertThat(e.getPassword()).isEqualTo("p");
                    assertThat(e.getApiKey()).isEqualTo("k");
                    assertThat(e.getSslBundle()).isEqualTo("b");
                    assertThat(e.isInsecure()).isTrue();
                    assertThat(e.getConnectTimeout()).isEqualTo(Duration.ofSeconds(2));
                    assertThat(e.getReadTimeout()).isEqualTo(Duration.ofMinutes(1));
                    assertThat(e.getIndexPrefix()).isEqualTo("traces");
                    assertThat(e.getShards()).isEqualTo(3);
                    assertThat(e.getReplicas()).isEqualTo(2);
                    assertThat(e.getIndexSize()).isEqualTo(DataSize.ofGigabytes(1));
                    assertThat(e.getIndexCount()).isEqualTo(4);
                    assertThat(e.getBatchSize()).isEqualTo(100);
                    assertThat(e.getFlushInterval()).isEqualTo(Duration.ofMillis(500));
                    assertThat(e.getQueueSize()).isEqualTo(50);
                    assertThat(e.getTermsSize()).isEqualTo(20);
                    assertThat(e.getRotationCheckInterval()).isEqualTo(Duration.ofMinutes(1));
                });
    }

    @Test
    void apiKeyWithUsernameFailsStartupNamingBothKeys() {
        assertElasticFails("both", "zico.store.elastic.api-key=k", "zico.store.elastic.username=u");
    }

    @Test
    void apiKeyWithPasswordFailsStartupNamingBothKeys() {
        assertElasticFails("both", "zico.store.elastic.api-key=k", "zico.store.elastic.password=p");
    }

    @Test
    void sslBundleWithInsecureFailsStartupNamingBothKeys() {
        assertElasticFails("ssl", "zico.store.elastic.ssl-bundle=b", "zico.store.elastic.insecure=true");
    }

    @Test
    void invalidIndexPrefixFailsStartup() {
        runner.withPropertyValues("zico.store.type=elastic", "zico.store.elastic.index-prefix=Bad!").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(messages(ctx.getStartupFailure())).contains("index-prefix must match");
        });
    }

    @Test
    void blankApiKeyCountsAsUnset() {
        runner.withPropertyValues("zico.store.type=elastic", "zico.store.elastic.url=http://127.0.0.1:1",
                "zico.store.elastic.api-key= ", "zico.store.elastic.username=u").run(ctx ->
                assertThat(messages(ctx.getStartupFailure())).doesNotContain("api-key")
                        .contains("Elasticsearch is not reachable"));
    }

    @Test
    void noElasticClientWithoutTheElasticStore() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(ElasticClient.class));
    }

    private void assertElasticFails(String kind, String... props) {
        String[] all = new String[props.length + 1];
        all[0] = "zico.store.type=elastic";
        System.arraycopy(props, 0, all, 1, props.length);
        runner.withPropertyValues(all).run(ctx -> {
            assertThat(ctx).hasFailed();
            String m = messages(ctx.getStartupFailure());
            if (kind.equals("ssl")) {
                assertThat(m).contains("zico.store.elastic.ssl-bundle").contains("zico.store.elastic.insecure");
            } else {
                assertThat(m).contains("zico.store.elastic.api-key").contains("zico.store.elastic.username")
                        .contains("zico.store.elastic.password");
            }
        });
    }

    /** Every message of the cause chain, one per line. */
    private static String messages(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (; t != null; t = t.getCause() == t ? null : t.getCause()) {
            sb.append(t.getMessage()).append('\n');
        }
        return sb.toString();
    }

    @Test
    void memoryMaxSizeBindsMegabytesAndGigabytes() {
        runner.withPropertyValues("zico.store.memory.max-size=2MB")
                .run(ctx -> assertThat(ctx.getBean(TraceStore.class).status().maxBytes()).isEqualTo(2 * MB));
        runner.withPropertyValues("zico.store.memory.max-size=512MB")
                .run(ctx -> assertThat(ctx.getBean(TraceStore.class).status().maxBytes()).isEqualTo(512 * MB));
        runner.withPropertyValues("zico.store.memory.max-size=2GB")
                .run(ctx -> assertThat(ctx.getBean(TraceStore.class).status().maxBytes()).isEqualTo(2048 * MB));
    }

    @Test
    void filesSettingsHaveTheirDefaults() {
        runner.run(ctx -> {
            ZicoStoreProperties.Files f = ctx.getBean(ZicoStoreProperties.class).getFiles();
            assertThat(f.getDir()).isEqualTo(Path.of("data/spans"));
            assertThat(f.getSegmentSize().toBytes()).isEqualTo(64 * MB);
            assertThat(f.getCompress()).isEqualTo(Compression.NONE);
            assertThat(f.getMaxSize().toBytes()).isEqualTo(1024 * MB);
            assertThat(f.getMaxAge()).isNull();
        });
    }

    @Test
    void filesTypeOpensAFilesStoreWithTheBoundSettings(@TempDir Path dir) {
        runner.withPropertyValues("zico.store.type=files", "zico.store.files.dir=" + dir,
                "zico.store.files.segment-size=1MB", "zico.store.files.compress=gzip",
                "zico.store.files.max-size=2GB", "zico.store.files.max-age=7d").run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    TraceStore store = ctx.getBean(TraceStore.class);
                    assertThat(store).isInstanceOf(FilesStore.class);
                    assertThat(store.status().type()).isEqualTo("files");
                    assertThat(store.status().maxBytes()).isEqualTo(2048 * MB);
                    ZicoStoreProperties.Files f = ctx.getBean(ZicoStoreProperties.class).getFiles();
                    assertThat(f.getDir()).isEqualTo(dir);
                    assertThat(f.getSegmentSize().toBytes()).isEqualTo(MB);
                    assertThat(f.getCompress()).isEqualTo(Compression.GZIP);
                    assertThat(f.getMaxAge()).isEqualTo(Duration.ofDays(7));
                });
    }

    @Test
    void filesMaxSizeBelowSegmentSizeFailsStartup(@TempDir Path dir) {
        runner.withPropertyValues("zico.store.type=files", "zico.store.files.dir=" + dir,
                "zico.store.files.segment-size=64MB", "zico.store.files.max-size=32MB").run(ctx ->
                assertThat(ctx).hasFailed());
    }

    @Test
    void collectorDefaultsAndSessionTimeoutBinds() {
        runner.run(ctx -> {
            ZicoCollectorProperties props = ctx.getBean(ZicoCollectorProperties.class);
            assertThat(props.getSessionTimeout()).isEqualTo(Duration.ofMinutes(15));
            assertThat(props.getMaxBodySize().toBytes()).isEqualTo(16 * MB);
        });
        runner.withPropertyValues("zico.collector.session-timeout=30s").run(ctx ->
                assertThat(ctx.getBean(ZicoCollectorProperties.class).getSessionTimeout())
                        .isEqualTo(Duration.ofSeconds(30)));
    }

    @Test
    void aUserClockReplacesTheSystemClock() {
        runner.withUserConfiguration(FixedClock.class).run(ctx ->
                assertThat(ctx.getBean(Clock.class)).isSameAs(FixedClock.CLOCK));
    }

    @Configuration(proxyBeanMethods = false)
    static class FixedClock {
        static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }
}
