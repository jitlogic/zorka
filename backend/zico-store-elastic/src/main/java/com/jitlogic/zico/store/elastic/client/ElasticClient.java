package com.jitlogic.zico.store.elastic.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal Elasticsearch REST client: the few APIs the Elasticsearch Store needs, on Spring {@link RestClient}
 * over the JDK {@link HttpClient}. Thread-safe; one instance per Store.
 */
public final class ElasticClient implements AutoCloseable {

    private static final Log LOG = LogFactory.getLog(ElasticClient.class);
    private static final Pattern INDEX_NAME = Pattern.compile("[a-z0-9_.*,+-]+");
    private static final int RAW_REASON_LIMIT = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The HTTP client this instance built and closes; null with a caller-supplied request factory. */
    private final HttpClient httpClient;
    private final RestClient rest;
    private final String base;

    /**
     * A client on its own JDK {@link HttpClient}: connect and read timeouts, TLS context and {@code insecure} of
     * {@code config} are applied. {@link #close()} closes the {@code HttpClient}.
     */
    public ElasticClient(ElasticConfig config) {
        this(config, httpClientOf(config));
    }

    private ElasticClient(ElasticConfig config, HttpClient httpClient) {
        this(config, jdkFactoryOf(httpClient, config), httpClient);
    }

    /**
     * A client that sends its requests through {@code requestFactory} (tests plug an in-memory Elasticsearch in
     * here). Base URL and {@code Authorization} header come from {@code config}; its {@code connectTimeout},
     * {@code readTimeout}, {@code sslContext} and {@code insecure} are <em>not</em> applied, they belong to the
     * factory. {@link #close()} does nothing: the factory stays the caller's.
     */
    public ElasticClient(ElasticConfig config, ClientHttpRequestFactory requestFactory) {
        this(config, Objects.requireNonNull(requestFactory, "requestFactory"), null);
    }

    private ElasticClient(ElasticConfig config, ClientHttpRequestFactory requestFactory, HttpClient owned) {
        this.httpClient = owned;
        var builder = RestClient.builder().requestFactory(requestFactory);
        var auth = authorizationOf(config);
        if (auth != null) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, auth);
        }
        this.rest = builder.build();
        var url = config.url().toString();
        this.base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static HttpClient httpClientOf(ElasticConfig config) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(config.connectTimeout())
                .sslContext(sslContextOf(config))
                .build();
    }

    private static JdkClientHttpRequestFactory jdkFactoryOf(HttpClient httpClient, ElasticConfig config) {
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(config.readTimeout());
        return factory;
    }

    private static SSLContext sslContextOf(ElasticConfig config) {
        if (config.sslContext() != null) {
            return config.sslContext();
        }
        try {
            if (config.insecure()) {
                var ctx = SSLContext.getInstance("TLS");
                ctx.init(null, new TrustManager[] {new TrustAllManager()}, null);
                return ctx;
            }
            return SSLContext.getDefault();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot create SSLContext", e);
        }
    }

    private static String authorizationOf(ElasticConfig config) {
        if (config.apiKey() != null) {
            return "ApiKey " + config.apiKey();
        }
        if (config.username() != null) {
            var pair = config.username() + ":" + (config.password() != null ? config.password() : "");
            return "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8));
        }
        return null;
    }

    // ---- API ----

    /** {@code GET /}. */
    public JsonNode info() {
        return call(HttpMethod.GET, "/", null, null, null);
    }

    /** {@code PUT /{index}} with settings and mappings. */
    public void createIndex(String index, JsonNode settingsAndMappings) {
        call(HttpMethod.PUT, "/" + name(index), null, json(settingsAndMappings), MediaType.APPLICATION_JSON_VALUE);
    }

    /** {@code DELETE /{index}}. */
    public void deleteIndex(String index) {
        call(HttpMethod.DELETE, "/" + name(index), null, null, null);
    }

    /** {@code POST /{indexPattern}/_search}. */
    public JsonNode search(String indexPattern, JsonNode body) {
        return call(
                HttpMethod.POST,
                "/" + name(indexPattern) + "/_search",
                null,
                json(body),
                MediaType.APPLICATION_JSON_VALUE);
    }

    /** {@code POST /_bulk}; per-item failures are reported in the result, not thrown. */
    public BulkResult bulk(List<BulkOp> ops) {
        if (ops.isEmpty()) {
            return new BulkResult(false, List.of());
        }
        var out = new ByteArrayOutputStream();
        for (var op : ops) {
            var action = JSON.createObjectNode();
            action.putObject("index").put("_index", name(op.index()));
            out.writeBytes(JSON.writeValueAsBytes(action));
            out.write('\n');
            out.writeBytes(JSON.writeValueAsBytes(op.doc()));
            out.write('\n');
        }
        var res = call(HttpMethod.POST, "/_bulk", null, out.toByteArray(), "application/x-ndjson");
        var items = new ArrayList<BulkResult.BulkItem>();
        for (var item : res.path("items")) {
            var op = item.properties().iterator().next().getValue();
            var err = op.path("error");
            items.add(new BulkResult.BulkItem(
                    op.path("status").asInt(0),
                    err.isObject() && err.hasNonNull("type") ? err.get("type").asString() : null,
                    err.isObject() && err.hasNonNull("reason") ? err.get("reason").asString() : null));
        }
        return new BulkResult(res.path("errors").asBoolean(false), List.copyOf(items));
    }

    /** {@code GET /_cat/indices/{pattern}}; no match gives an empty list. */
    public List<IndexInfo> catIndices(String pattern) {
        JsonNode rows;
        try {
            rows = call(
                    HttpMethod.GET,
                    "/_cat/indices/" + name(pattern),
                    "format=json&bytes=b&h=index,health,status,docs.count,store.size",
                    null,
                    null);
        } catch (ElasticException e) {
            if (e.isNotFound()) {
                return List.of();
            }
            throw e;
        }
        var result = new ArrayList<IndexInfo>();
        if (rows != null) {
            for (var row : rows) {
                result.add(new IndexInfo(
                        row.path("index").asString(),
                        text(row, "health"),
                        text(row, "status"),
                        number(row, "docs.count"),
                        number(row, "store.size")));
            }
        }
        return List.copyOf(result);
    }

    /** {@code GET /{index}/_stats/docs,store}, summed over all matching indices. */
    public IndexStats stats(String index) {
        var all = call(HttpMethod.GET, "/" + name(index) + "/_stats/docs,store", null, null, null)
                .path("_all");
        return new IndexStats(
                all.path("primaries").path("docs").path("count").asLong(0),
                all.path("primaries").path("store").path("size_in_bytes").asLong(0),
                all.path("total").path("store").path("size_in_bytes").asLong(0));
    }

    /** {@code POST /{index}/_forcemerge}, not waiting for completion. */
    public void forceMerge(String index, int maxSegments) {
        call(
                HttpMethod.POST,
                "/" + name(index) + "/_forcemerge",
                "max_num_segments=" + maxSegments + "&wait_for_completion=false",
                null,
                null);
    }

    /** {@code POST /{indexPattern}/_refresh}. */
    public void refresh(String indexPattern) {
        call(HttpMethod.POST, "/" + name(indexPattern) + "/_refresh", null, null, null);
    }

    @Override
    public void close() {
        if (httpClient != null) {
            httpClient.close();
        }
    }

    // ---- plumbing ----

    private static String name(String index) {
        if (index == null || !INDEX_NAME.matcher(index).matches() || index.chars().allMatch(c -> c == '.')) {
            throw new IllegalArgumentException("Illegal index name or pattern: " + index);
        }
        return index;
    }

    private static String text(JsonNode row, String field) {
        var v = row.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    /** A {@code _cat} number: a string, or null for closed indexes. */
    private static long number(JsonNode row, String field) {
        var v = text(row, field);
        return v == null || v.isEmpty() ? 0 : Long.parseLong(v);
    }

    private static byte[] json(JsonNode node) {
        return JSON.writeValueAsBytes(node);
    }

    /** Sends one request; returns the parsed JSON response (null for an empty body). */
    private JsonNode call(HttpMethod method, String path, String query, byte[] body, String contentType) {
        var uri = URI.create(base + path + (query != null ? "?" + query : ""));
        var started = System.nanoTime();
        int status = 0;
        try {
            var req = rest.method(method).uri(uri).header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
            if (body != null) {
                req = req.header(HttpHeaders.CONTENT_TYPE, contentType).body(body);
            }
            var resp = req.exchange((r, response) -> new Response(
                    response.getStatusCode().value(), response.getBody().readAllBytes()));
            status = resp.status();
            if (status < 200 || status >= 300) {
                throw errorOf(resp, method, path);
            }
            return resp.body().length == 0 ? null : JSON.readTree(resp.body());
        } catch (ResourceAccessException e) {
            throw ioError(e, method, path);
        } catch (JacksonException e) {
            throw new ElasticException(
                    status, null, "Unparsable response body: " + e.getOriginalMessage(), method.name(), path, e);
        } finally {
            if (LOG.isDebugEnabled()) {
                LOG.debug(method.name() + " " + path + " -> " + status + " ("
                        + (System.nanoTime() - started) / 1_000_000 + " ms)");
            }
        }
    }

    private record Response(int status, byte[] body) {}

    private static ElasticException errorOf(Response resp, HttpMethod method, String path) {
        var raw = new String(resp.body(), StandardCharsets.UTF_8);
        String type = null;
        String reason = null;
        try {
            var err = JSON.readTree(resp.body()).get("error");
            if (err != null && err.isObject()) {
                type = err.hasNonNull("type") ? err.get("type").asString() : null;
                reason = err.hasNonNull("reason") ? err.get("reason").asString() : null;
            } else if (err != null && err.isString()) {
                reason = err.asString();
            }
        } catch (JacksonException e) {
            // not JSON: keep the raw body below
        }
        if (type == null && reason == null) {
            reason = raw.length() > RAW_REASON_LIMIT ? raw.substring(0, RAW_REASON_LIMIT) : raw;
            if (reason.isEmpty()) {
                reason = null;
            }
        }
        return new ElasticException(resp.status(), type, reason, method.name(), path, null);
    }

    private static ElasticException ioError(ResourceAccessException e, HttpMethod method, String path) {
        // Spring's wrapper message carries the full URL; report the I/O exception itself.
        Throwable cause = e.getCause() instanceof IOException io ? io : e;
        return new ElasticException(0, null, cause.toString(), method.name(), path, cause);
    }

}
