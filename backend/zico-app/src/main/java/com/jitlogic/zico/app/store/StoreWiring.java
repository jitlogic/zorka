package com.jitlogic.zico.app.store;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import com.jitlogic.zico.store.elastic.ElasticStore;
import com.jitlogic.zico.store.elastic.ElasticStoreConfig;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticConfig;
import com.jitlogic.zico.store.files.FilesStore;
import com.jitlogic.zico.store.files.FilesStoreConfig;
import java.time.Clock;
import java.util.Locale;
import javax.net.ssl.SSLContext;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.StringUtils;

/**
 * The selected Store ({@code zico.store.type}), the {@link AgentSessions} on top of it and the {@link Clock}. Spring
 * calls the Store's {@code close()} on shutdown (for {@code elastic}: before closing its {@link ElasticClient}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ZicoStoreProperties.class, ZicoCollectorProperties.class})
@EnableScheduling
public class StoreWiring {

    private static final Log LOG = LogFactory.getLog(StoreWiring.class);
    private static final String ES = "zico.store.elastic.";

    /** One case per Store type built into zico; a type without a case fails startup. */
    @Bean
    TraceStore traceStore(ZicoStoreProperties props, Clock clock, ObjectProvider<ElasticClient> elasticClient) {
        return switch (props.getType()) {
            case MEMORY -> new MemoryStore(new MemoryStoreConfig(props.getMemory().getMaxSize().toBytes()));
            case FILES -> {
                ZicoStoreProperties.Files f = props.getFiles();
                yield FilesStore.open(new FilesStoreConfig(f.getDir(), f.getSegmentSize().toBytes(), f.getCompress(),
                        f.getMaxSize().toBytes(), f.getMaxAge()), clock);
            }
            case ELASTIC -> {
                ZicoStoreProperties.Elastic e = props.getElastic();
                ElasticStore store = new ElasticStore(elasticClient.getObject(), new ElasticStoreConfig(
                        e.getIndexPrefix(), e.getShards(), e.getReplicas(), e.getIndexSize().toBytes(),
                        e.getIndexCount(), e.getBatchSize(), e.getFlushInterval(), e.getQueueSize(),
                        e.getTermsSize(), e.getRotationCheckInterval()));
                store.start();
                yield store;
            }
            default -> throw new IllegalStateException("zico.store.type '"
                    + props.getType().name().toLowerCase(Locale.ROOT) + "' is not available in this build");
        };
    }

    /**
     * The Elasticsearch client of the {@code elastic} Store, from {@code zico.store.elastic.*}. A bean, so Spring
     * closes it after the Store.
     */
    @Bean
    @ConditionalOnProperty(name = "zico.store.type", havingValue = "elastic")
    ElasticClient elasticClient(ZicoStoreProperties props, ObjectProvider<SslBundles> sslBundles) {
        ZicoStoreProperties.Elastic e = props.getElastic();
        String username = blankToNull(e.getUsername());
        String password = blankToNull(e.getPassword());
        String apiKey = blankToNull(e.getApiKey());
        String bundle = blankToNull(e.getSslBundle());
        if (apiKey != null && (username != null || password != null)) {
            throw new IllegalStateException(ES + "api-key cannot be combined with " + ES + "username or " + ES
                    + "password");
        }
        if (bundle != null && e.isInsecure()) {
            throw new IllegalStateException(ES + "ssl-bundle cannot be combined with " + ES + "insecure: true");
        }
        SSLContext ssl = null;
        if (bundle != null) {
            SslBundles bundles = sslBundles.getIfAvailable();
            if (bundles == null) {
                throw new IllegalStateException(ES + "ssl-bundle '" + bundle + "' set, but no SSL bundles exist");
            }
            ssl = bundles.getBundle(bundle).createSslContext();
        }
        if (e.isInsecure()) {
            LOG.warn(ES + "insecure is true: any Elasticsearch certificate and host name is accepted");
        }
        return new ElasticClient(new ElasticConfig(e.getUrl(), username, password, apiKey, ssl, e.isInsecure(),
                e.getConnectTimeout(), e.getReadTimeout()));
    }

    private static String blankToNull(String s) {
        return StringUtils.hasText(s) ? s : null;
    }

    @Bean
    AgentSessions agentSessions(TraceStore store, ZicoCollectorProperties props, Clock clock) {
        return new AgentSessions(store, new AgentSessionsConfig(props.getSessionTimeout()), clock);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SessionExpiry sessionExpiry(AgentSessions sessions) {
        return new SessionExpiry(sessions);
    }
}
