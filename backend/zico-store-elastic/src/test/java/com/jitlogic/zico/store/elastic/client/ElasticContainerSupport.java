package com.jitlogic.zico.store.elastic.client;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

/**
 * One Elasticsearch container per JVM, started lazily on first use and shared by every test class (removed at
 * JVM exit by Testcontainers' Ryuk). Test classes using it are annotated
 * {@code @Testcontainers(disabledWithoutDocker = true)} so they are skipped, not failed, without Docker.
 */
public final class ElasticContainerSupport {

    /** Elasticsearch image (newest 9.x patch at the time of writing). */
    public static final String IMAGE = "docker.elastic.co/elasticsearch/elasticsearch:9.6.0";

    public static final String USERNAME = "elastic";
    public static final String PASSWORD = "changeme";

    private static ElasticsearchContainer container;
    private static ElasticClient client;
    private static int starts;

    private ElasticContainerSupport() {}

    /** The shared container, started on first call. */
    public static synchronized ElasticsearchContainer container() {
        if (container == null) {
            var c = new ElasticsearchContainer(IMAGE)
                    .withPassword(PASSWORD)
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                    .withStartupTimeout(Duration.ofMinutes(5));
            c.start();
            container = c;
            starts++;
        }
        return container;
    }

    /** HTTPS URL, {@code elastic}/{@code changeme}, trust of the container CA, timeouts 5 s / 30 s. */
    public static ElasticConfig config() {
        var c = container();
        return new ElasticConfig(
                URI.create("https://" + c.getHttpHostAddress()),
                USERNAME,
                PASSWORD,
                null,
                sslContext(),
                false,
                Duration.ofSeconds(5),
                Duration.ofSeconds(30));
    }

    /** A client shared by all test classes (never closed; lives as long as the container). */
    public static synchronized ElasticClient client() {
        if (client == null) {
            client = new ElasticClient(config());
        }
        return client;
    }

    /** {@link SSLContext} trusting only the container's CA. */
    public static SSLContext sslContext() {
        return container().createSslContextFromCa();
    }

    /** The container's CA certificate in PEM form (for SSL bundle tests). */
    public static String caCertPem() {
        return new String(
                container().caCertAsBytes().orElseThrow(() -> new IllegalStateException("container has no CA cert")),
                java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** A fresh random lowercase index prefix; a test class keeps one in a static field for isolation. */
    public static String uniquePrefix() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    /** How many times this JVM started the container (for the one-container-per-JVM test). */
    static synchronized int starts() {
        return starts;
    }
}
