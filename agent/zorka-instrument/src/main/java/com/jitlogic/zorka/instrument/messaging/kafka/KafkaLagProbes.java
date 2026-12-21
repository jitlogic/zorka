/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Consumer lag and rebalance counts of kafka-clients 3.3–4.x, read from each consumer's own metric registry
 * (group {@code kafka}).
 *
 * <ul>
 *   <li>{@code KAFKA_CONSUMER_INIT}: on return of the package-private
 *       {@code KafkaConsumer(ConsumerConfig, Deserializer, Deserializer)}, where every public constructor ends, offers
 *       {@code (consumer, config)} to a lock-free queue bounded by {@code metrics.series.max}; a full queue drops the
 *       consumer and counts it in {@code StateDropped}. Nothing else runs on the application thread.</li>
 *   <li>Each collection cycle (collector thread) drains the queue into weakly held entries (identity, at most
 *       {@code metrics.series.max}), drops collected and closed consumers, and reads each registry
 *       ({@code metrics}, or {@code delegate.metrics} from 3.7): {@code messaging.kafka.consumer.lag} is the sum of
 *       the {@code records-lag} of the sensors named {@code <topic>-<partition>.records-lag}, per group and topic over
 *       all live consumers; {@code messaging.kafka.consumer.rebalances} grows by each consumer's
 *       {@code rebalance-total} and {@code failed-rebalance-total} ({@code error.type=_OTHER}) deltas.</li>
 * </ul>
 *
 * <p>Only fields are read from the client's objects; the only calls are {@code Sensor.metrics()} (a copy under the
 * sensor's lock) and {@code KafkaMetric.metricValue()}, which the client's JMX reporter makes from other threads
 * too. No consumer method is ever called, so the consumer's single-thread guard is never taken. A consumer whose read
 * throws is skipped for the cycle, with one warning per consumer class.</p>
 */
final class KafkaLagProbes {

    static final String LAG = "messaging.kafka.consumer.lag";
    static final String REBALANCES = "messaging.kafka.consumer.rebalances";

    static final String CONSUMER_CONFIG = "org.apache.kafka.clients.consumer.ConsumerConfig";
    static final String DESERIALIZER = "org.apache.kafka.common.serialization.Deserializer";

    private static final String ERROR_TYPE_ATTR = "error.type";
    private static final String OTHER = "_OTHER";
    private static final String LAG_SUFFIX = ".records-lag";
    private static final String RECORDS_LAG = "records-lag";
    private static final String REBALANCE_TOTAL = "rebalance-total";
    private static final String FAILED_REBALANCE_TOTAL = "failed-rebalance-total";

    private static final String THIS = "THIS";
    private static final String CONFIG = "CONFIG";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final Spy spy;
    private final Dyn dyn;
    private final ModuleLog log;
    private final GaugeMetric lag;
    private final CounterMetric rebalances;

    /** Constructed consumers with their configuration, not drained yet (application threads offer). */
    private final ConcurrentLinkedQueue<Object[]> queue = new ConcurrentLinkedQueue<Object[]>();
    private final AtomicInteger pending = new AtomicInteger();
    private volatile int seriesMax;

    // Collector thread only.
    private final List<Entry> entries = new ArrayList<Entry>();
    private Set<List<String>> lastLag = Collections.emptySet();
    private final Set<String> warnedClasses = new HashSet<String>();
    private boolean boundWarned;
    private final KafkaReplyTopics replies;

    /** A tracked consumer: weakly, with its group and the totals already counted. */
    private static final class Entry {
        final WeakReference<Object> ref;
        final String group;
        double rebalances;
        double failed;

        Entry(Object consumer, String group) {
            this.ref = new WeakReference<Object>(consumer);
            this.group = group;
        }
    }

    KafkaLagProbes(ModuleContext ctx, ProbeGroup group, KafkaReplyTopics replies) {
        this.ctx = ctx;
        this.replies = replies;
        this.group = group;
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.log = ctx.log();
        lag = group.metrics().gauge(LAG, "{message}", LAG, MessagingMetrics.GROUP, MessagingMetrics.DESTINATION);
        rebalances = group.metrics().counter(REBALANCES, "{rebalance}", REBALANCES, MessagingMetrics.GROUP,
            ERROR_TYPE_ATTR);
        seriesMax = MetricsModule.seriesMax(ctx);
    }

    void register() {
        if (!group.enabled()) {
            return;
        }
        group.metrics().onCollect(this::collect);
        group.add(
            spy.instrument("KAFKA_CONSUMER_INIT")
                .include(spy.byMethod(0, KafkaClientProbes.CONSUMER, "<init>", null, CONSUMER_CONFIG, DESERIALIZER,
                    DESERIALIZER, Spy.SM_NOARGS))
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchArg(CONFIG, 1), enqueue()));
    }

    /** Application thread: one atomic against the bound and one lock-free offer. */
    private SpyProcessor enqueue() {
        return rec -> {
            try {
                Object consumer = rec.get(THIS);
                if (consumer != null) {
                    if (pending.incrementAndGet() > seriesMax) {
                        pending.decrementAndGet();
                        MetricsModule.countStateDropped();
                    } else {
                        queue.offer(new Object[]{consumer, rec.get(CONFIG)});
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** One collection cycle (collector thread). */
    void collect() {
        try {
            seriesMax = MetricsModule.seriesMax(ctx);
            drain();
            Map<List<String>, Double> sums = new HashMap<List<String>, Double>();
            for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
                Entry e = it.next();
                Object consumer = e.ref.get();
                if (consumer == null || !read(e, consumer, sums)) {
                    it.remove();
                }
            }
            for (Map.Entry<List<String>, Double> s : sums.entrySet()) {
                lag.set(s.getValue(), s.getKey().get(0), s.getKey().get(1));
            }
            for (List<String> old : lastLag) {
                if (!sums.containsKey(old)) {
                    lag.remove(old.get(0), old.get(1));
                }
            }
            lastLag = sums.keySet();
        } catch (Throwable e) {
            warn("collector", e);
        }
    }

    /**
     * Drops collected and closed entries, then moves queued consumers into entries: identity, not tracked yet, open,
     * with a registry, within the bound.
     */
    private void drain() {
        Map<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
        for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
            Object c = it.next().ref.get();
            if (c == null || closed(target(c))) {
                it.remove();
            } else {
                seen.put(c, Boolean.TRUE);
            }
        }
        Object[] p;
        while ((p = queue.poll()) != null) {
            pending.decrementAndGet();
            Object consumer = p[0];
            if (seen.put(consumer, Boolean.TRUE) != null) {
                continue;
            }
            Object target = target(consumer);
            if (dyn.get(target, ".metrics") == null) {
                String cls = consumer.getClass().getName();
                warnOnce("registry " + cls, "Kafka consumer " + cls
                    + " has no metric registry (metrics, delegate.metrics): its lag is not exported.");
                continue;
            }
            if (closed(target)) {
                continue;
            }
            if (entries.size() >= seriesMax) {
                MetricsModule.countStateDropped();
                if (!boundWarned) {
                    boundWarned = true;
                    log.warn("Kafka consumer lag: reached {} live consumers (metrics.series.max): further consumers "
                        + "are not tracked (counted in StateDropped).", seriesMax);
                }
                continue;
            }
            entries.add(new Entry(consumer, groupOf(p[1])));
        }
    }

    /** @return the {@code group.id} of a {@code ConsumerConfig} ({@code AbstractConfig.values}), or null */
    private String groupOf(Object config) {
        try {
            Object values = config != null ? dyn.field(config, "values") : null;
            Object g = values instanceof Map ? ((Map<?, ?>) values).get("group.id") : null;
            return g instanceof String ? (String) g : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * @return the object holding the registry and the closed flag: the {@code delegate} (3.7+), or the consumer itself
     *     (3.3–3.6). Silent reads: each layout lacks the other's fields.
     */
    private Object target(Object consumer) {
        Object d = dyn.get(consumer, ".delegate");
        return d != null ? d : consumer;
    }

    private boolean closed(Object target) {
        return Boolean.TRUE.equals(dyn.get(target, ".closed"));
    }

    /**
     * Reads one consumer into {@code sums} and adds its rebalance deltas; a read that throws leaves both untouched.
     *
     * @return false when the entry is to be dropped (its registry is gone)
     */
    private boolean read(Entry e, Object consumer, Map<List<String>, Double> sums) {
        try {
            Object registry = dyn.get(target(consumer), ".metrics");
            if (registry == null) {
                return false;
            }
            Map<String, Double> topics = new HashMap<String, Double>();
            Object sensors = dyn.field(registry, "sensors");
            if (sensors instanceof Map) {
                for (Map.Entry<?, ?> s : ((Map<?, ?>) sensors).entrySet()) {
                    String topic = topicOf(s.getKey());
                    Double v = topic != null ? recordsLag(s.getValue()) : null;
                    if (v != null) {
                        Double prev = topics.get(topic);
                        topics.put(topic, prev != null ? prev + v : v);
                    }
                }
            }
            double[] totals = new double[2];
            Object metrics = dyn.field(registry, "metrics");
            if (metrics instanceof Map) {
                for (Map.Entry<?, ?> m : ((Map<?, ?>) metrics).entrySet()) {
                    Object name = dyn.field(m.getKey(), "name");
                    int i = REBALANCE_TOTAL.equals(name) ? 0 : FAILED_REBALANCE_TOTAL.equals(name) ? 1 : -1;
                    Double v = i >= 0 ? finite(dyn.call(m.getValue(), "metricValue")) : null;
                    if (v != null) {
                        totals[i] += v;
                    }
                }
            }
            for (Map.Entry<String, Double> t : topics.entrySet()) {
                List<String> key = Arrays.asList(e.group,
                    MessagingDestinations.label(t.getKey(), replies.isReply(t.getKey()), false));
                Double prev = sums.get(key);
                sums.put(key, prev != null ? prev + t.getValue() : t.getValue());
            }
            if (totals[0] > e.rebalances) {
                rebalances.add((long) (totals[0] - e.rebalances), e.group, null);
                e.rebalances = totals[0];
            }
            if (totals[1] > e.failed) {
                rebalances.add((long) (totals[1] - e.failed), e.group, OTHER);
                e.failed = totals[1];
            }
        } catch (Throwable ex) {
            warn(consumer.getClass().getName(), ex);
        }
        return true;
    }

    /** @return the topic of a sensor named {@code <topic>-<partition>.records-lag}, or null for any other sensor */
    static String topicOf(Object sensorName) {
        if (!(sensorName instanceof String) || !((String) sensorName).endsWith(LAG_SUFFIX)) {
            return null;
        }
        String tp = ((String) sensorName).substring(0, ((String) sensorName).length() - LAG_SUFFIX.length());
        int dash = tp.lastIndexOf('-');
        return dash > 0 ? tp.substring(0, dash) : null;
    }

    /** @return the {@code records-lag} value of a sensor, or null (none, not finite, a failed read) */
    private Double recordsLag(Object sensor) {
        Object list = sensor != null ? dyn.call(sensor, "metrics") : null;
        if (list instanceof List) {
            for (Object m : (List<?>) list) {
                Object mn = m != null ? dyn.field(m, "metricName") : null;
                if (mn != null && RECORDS_LAG.equals(dyn.field(mn, "name"))) {
                    return finite(dyn.call(m, "metricValue"));
                }
            }
        }
        return null;
    }

    private static Double finite(Object v) {
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
        }
        return null;
    }

    private void warn(String cls, Throwable e) {
        warnOnce("read " + cls, "Kafka consumer lag: reading a " + cls + " failed (skipped for this cycle): " + e);
    }

    /** Logs {@code msg} once per {@code key} (a kind of problem and a consumer class). */
    private void warnOnce(String key, String msg) {
        if (warnedClasses.add(key)) {
            log.warn(msg);
        }
    }
}
