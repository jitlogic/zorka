package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticException;
import com.jitlogic.zico.store.elastic.client.IndexInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * The active index and its size-based rotation: {@code <prefix>-spans-%06d}, the highest number active. Every
 * {@code rotationCheckInterval}, {@link #check()} rotates when the active index's primaries exceed
 * {@code indexSizeBytes}, then deletes the oldest indexes while more than {@code indexCount} exist. Only concrete
 * names matching {@code ^<prefix>-spans-(\d{6,18})$} are used (Elasticsearch refuses wildcard deletes).
 */
final class IndexRotation {

    private static final Log LOG = LogFactory.getLog(IndexRotation.class);

    /** A concrete index of this Store and its number. */
    record Index(String name, long number) {
    }

    private final ElasticClient client;
    private final ElasticStoreConfig cfg;
    private final Pattern names;
    private final Object lock = new Object();
    private volatile String active;
    private ScheduledExecutorService scheduler;

    IndexRotation(ElasticClient client, ElasticStoreConfig cfg) {
        this.client = client;
        this.cfg = cfg;
        this.names = Pattern.compile("^" + Pattern.quote(cfg.indexPrefix() + "-spans-") + "(\\d{6,18})$");
    }

    String name(long number) {
        return String.format("%s-spans-%06d", cfg.indexPrefix(), number);
    }

    /** The index new Spans go to. */
    String active() {
        return active;
    }

    /** Picks the highest existing index, or creates {@code 000001}. */
    void start() {
        synchronized (lock) {
            List<Index> existing = indexes();
            if (existing.isEmpty()) {
                create(name(1));
                active = name(1);
            } else {
                active = existing.get(existing.size() - 1).name();
            }
            LOG.info("Active Elasticsearch index: " + active);
        }
    }

    /** Runs {@link #check()} every {@code rotationCheckInterval} on a daemon thread. */
    void schedule() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "zico-elastic-rotation");
            t.setDaemon(true);
            return t;
        });
        long ms = cfg.rotationCheckInterval().toMillis();
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                check();
            } catch (RuntimeException e) {
                LOG.warn("Elasticsearch index rotation check failed: " + e.getMessage());
            }
        }, ms, ms, TimeUnit.MILLISECONDS);
    }

    void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** Rotates when the active index is over size, then applies the index-count limit. */
    void check() {
        synchronized (lock) {
            long size = client.stats(active).primariesStoreBytes();
            if (size > cfg.indexSizeBytes()) {
                LOG.info("Active index " + active + " has " + size + " bytes (limit " + cfg.indexSizeBytes()
                        + "): rotating");
                rotateLocked();
            }
            List<Index> all = indexes();
            for (int i = 0; i < all.size() - cfg.indexCount(); i++) {
                String old = all.get(i).name();
                if (old.equals(active)) {
                    break;
                }
                LOG.info("Deleting index " + old + " (index-count " + cfg.indexCount() + ")");
                client.deleteIndex(old);
            }
        }
    }

    /** Creates the next index, switches the writer to it and merges the previous one to one segment. */
    void rotate() {
        synchronized (lock) {
            rotateLocked();
        }
    }

    private void rotateLocked() {
        String previous = active;
        long next = number(previous) + 1;
        for (Index i : indexes()) {
            next = Math.max(next, i.number() + 1);
        }
        String created = name(next);
        create(created);
        active = created;
        LOG.info("Rotated Elasticsearch index " + previous + " -> " + created);
        try {
            client.forceMerge(previous, 1);
        } catch (ElasticException e) {
            LOG.warn("Force merge of " + previous + " failed: " + e.getMessage());
        }
    }

    private void create(String index) {
        try {
            client.createIndex(index, SpanDocs.mapping(cfg));
        } catch (ElasticException e) {
            if (!e.isConflict()) {
                throw e;
            }
        }
    }

    private long number(String index) {
        Matcher m = names.matcher(index);
        if (!m.matches()) {
            throw new IllegalStateException("not an index of this Store: " + index);
        }
        return Long.parseLong(m.group(1));
    }

    /** The concrete indexes of this Store, oldest (lowest number) first. */
    List<Index> indexes() {
        return indexesOf(client.catIndices(cfg.pattern()));
    }

    List<Index> indexesOf(List<IndexInfo> rows) {
        List<Index> out = new ArrayList<>();
        for (IndexInfo i : rows) {
            Matcher m = names.matcher(i.name());
            if (m.matches()) {
                out.add(new Index(i.name(), Long.parseLong(m.group(1))));
            }
        }
        out.sort(Comparator.comparingLong(Index::number));
        return out;
    }

    boolean isStoreIndex(String name) {
        return names.matcher(name).matches();
    }
}
