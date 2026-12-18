package com.jitlogic.zico.app.store;

import com.jitlogic.zico.store.files.Compression;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/** {@code zico.store.*}: which Store keeps the Spans, and its settings. */
@ConfigurationProperties("zico.store")
public class ZicoStoreProperties {

    /** Store type: {@code memory}, {@code elastic} or {@code files}. */
    private Type type = Type.MEMORY;

    /** Settings of the memory Store. */
    private Memory memory = new Memory();

    /** Settings of the files Store. */
    private Files files = new Files();

    /** Settings of the Elasticsearch Store. */
    private Elastic elastic = new Elastic();

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public Memory getMemory() {
        return memory;
    }

    public void setMemory(Memory memory) {
        this.memory = memory;
    }

    public Files getFiles() {
        return files;
    }

    public void setFiles(Files files) {
        this.files = files;
    }

    public Elastic getElastic() {
        return elastic;
    }

    public void setElastic(Elastic elastic) {
        this.elastic = elastic;
    }

    /** Store types. */
    public enum Type {
        /** In memory, lost on restart. */
        MEMORY,
        /** Elasticsearch 8.x or 9.x. */
        ELASTIC,
        /** Files on local disk. */
        FILES
    }

    /** {@code zico.store.memory.*}. */
    public static class Memory {

        /** Cap of the stored Spans' estimated size; the oldest Spans are evicted beyond it. */
        private DataSize maxSize = DataSize.ofMegabytes(256);

        public DataSize getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(DataSize maxSize) {
            this.maxSize = maxSize;
        }
    }

    /** {@code zico.store.files.*}. */
    public static class Files {

        /** Directory of the JSON Lines segments; created if missing. */
        private Path dir = Path.of("data/spans");

        /** A new segment starts when the uncompressed bytes of the current one reach this size. */
        private DataSize segmentSize = DataSize.ofMegabytes(64);

        /** Compression of new segments: {@code none} or {@code gzip}. */
        private Compression compress = Compression.NONE;

        /** On-disk size of all segments; the oldest segments are deleted beyond it. */
        private DataSize maxSize = DataSize.ofGigabytes(1);

        /** Segments last modified longer ago are deleted; unset = no age limit. */
        private Duration maxAge;

        public Path getDir() {
            return dir;
        }

        public void setDir(Path dir) {
            this.dir = dir;
        }

        public DataSize getSegmentSize() {
            return segmentSize;
        }

        public void setSegmentSize(DataSize segmentSize) {
            this.segmentSize = segmentSize;
        }

        public Compression getCompress() {
            return compress;
        }

        public void setCompress(Compression compress) {
            this.compress = compress;
        }

        public DataSize getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(DataSize maxSize) {
            this.maxSize = maxSize;
        }

        public Duration getMaxAge() {
            return maxAge;
        }

        public void setMaxAge(Duration maxAge) {
            this.maxAge = maxAge;
        }
    }

    /** {@code zico.store.elastic.*}. */
    public static class Elastic {

        /** Base URL of Elasticsearch, e.g. {@code https://es.example.com:9200}. */
        private URI url = URI.create("http://localhost:9200");

        /** Basic auth user; unset = no Basic auth. */
        private String username;

        /** Basic auth password. */
        private String password;

        /** API key (the {@code encoded} value); cannot be combined with {@code username}/{@code password}. */
        private String apiKey;

        /** Name of a Spring Boot SSL bundle ({@code spring.ssl.bundle.*}) trusting the Elasticsearch certificate; unset = the JDK trust store. */
        private String sslBundle;

        /** Accept any server certificate and host name (testing only; logged as a warning); cannot be combined with {@code ssl-bundle}. */
        private boolean insecure = false;

        /** TCP connect timeout. */
        private Duration connectTimeout = Duration.ofSeconds(5);

        /** Time to wait for a response. */
        private Duration readTimeout = Duration.ofSeconds(30);

        /** Index names are {@code <index-prefix>-spans-NNNNNN}; lowercase letters, digits, {@code _} and {@code -}. */
        private String indexPrefix = "zico";

        /** Primary shards of new indexes. */
        private int shards = 1;

        /** Replicas of new indexes. */
        private int replicas = 0;

        /** The active index is rotated when its primary store size exceeds this. */
        private DataSize indexSize = DataSize.ofGigabytes(16);

        /** The oldest indexes are deleted while more than this many exist. */
        private int indexCount = 16;

        /** Most Spans per bulk request. */
        private int batchSize = 500;

        /** A bulk request is sent at the latest this long after its first Span was queued. */
        private Duration flushInterval = Duration.ofSeconds(1);

        /** Spans waiting to be written; more are dropped (and counted). */
        private int queueSize = 10000;

        /** Most attribute names and values returned by the attribute lookups. */
        private int termsSize = 1000;

        /** How often the active index size is checked for rotation. */
        private Duration rotationCheckInterval = Duration.ofSeconds(30);

        public URI getUrl() {
            return url;
        }

        public void setUrl(URI url) {
            this.url = url;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getSslBundle() {
            return sslBundle;
        }

        public void setSslBundle(String sslBundle) {
            this.sslBundle = sslBundle;
        }

        public boolean isInsecure() {
            return insecure;
        }

        public void setInsecure(boolean insecure) {
            this.insecure = insecure;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getReadTimeout() {
            return readTimeout;
        }

        public void setReadTimeout(Duration readTimeout) {
            this.readTimeout = readTimeout;
        }

        public String getIndexPrefix() {
            return indexPrefix;
        }

        public void setIndexPrefix(String indexPrefix) {
            this.indexPrefix = indexPrefix;
        }

        public int getShards() {
            return shards;
        }

        public void setShards(int shards) {
            this.shards = shards;
        }

        public int getReplicas() {
            return replicas;
        }

        public void setReplicas(int replicas) {
            this.replicas = replicas;
        }

        public DataSize getIndexSize() {
            return indexSize;
        }

        public void setIndexSize(DataSize indexSize) {
            this.indexSize = indexSize;
        }

        public int getIndexCount() {
            return indexCount;
        }

        public void setIndexCount(int indexCount) {
            this.indexCount = indexCount;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public Duration getFlushInterval() {
            return flushInterval;
        }

        public void setFlushInterval(Duration flushInterval) {
            this.flushInterval = flushInterval;
        }

        public int getQueueSize() {
            return queueSize;
        }

        public void setQueueSize(int queueSize) {
            this.queueSize = queueSize;
        }

        public int getTermsSize() {
            return termsSize;
        }

        public void setTermsSize(int termsSize) {
            this.termsSize = termsSize;
        }

        public Duration getRotationCheckInterval() {
            return rotationCheckInterval;
        }

        public void setRotationCheckInterval(Duration rotationCheckInterval) {
            this.rotationCheckInterval = rotationCheckInterval;
        }
    }
}
