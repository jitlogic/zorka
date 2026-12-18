package com.jitlogic.zico.store.elastic.client;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import javax.net.ssl.SSLContext;

/**
 * Connection settings of an {@link ElasticClient}.
 *
 * @param url            base URL of Elasticsearch, e.g. {@code https://localhost:9200}
 * @param username       Basic auth user, or null
 * @param password       Basic auth password, or null
 * @param apiKey         the {@code encoded} API key value, or null
 * @param sslContext     TLS context (trust store, optional client key), or null for the JDK default
 * @param insecure       accept every server certificate and host name
 * @param connectTimeout TCP connect timeout
 * @param readTimeout    time to wait for a response
 */
public record ElasticConfig(
        URI url,
        String username,
        String password,
        String apiKey,
        SSLContext sslContext,
        boolean insecure,
        Duration connectTimeout,
        Duration readTimeout) {

    public ElasticConfig {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(connectTimeout, "connectTimeout");
        Objects.requireNonNull(readTimeout, "readTimeout");
        if (apiKey != null && (username != null || password != null)) {
            throw new IllegalArgumentException("apiKey cannot be combined with username/password");
        }
        if (sslContext != null && insecure) {
            throw new IllegalArgumentException("sslContext cannot be combined with insecure");
        }
    }

    @Override
    public String toString() {
        return "ElasticConfig[url=" + url + ", insecure=" + insecure + "]";
    }
}
