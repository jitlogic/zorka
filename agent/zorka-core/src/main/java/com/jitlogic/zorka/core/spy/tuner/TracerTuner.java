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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy.tuner;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.util.KVSortingHeap;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.SpyRetransformer;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.jitlogic.zorka.core.AgentConfigProps.*;
import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;

public class TracerTuner extends ZorkaAsyncThread<TraceTuningStats> {

    private boolean trace;

    private long calls;

    private volatile long lastCalls;

    private int[] ranks;

    /** Interval between tuning cycles. */
    private long interval;

    private int rankSize;

    /** If true, automatic methods exclusion will be enabled. */
    private boolean auto;

    /** Maximum number of methods to exclude in one cycle. */
    private int maxItems;

    /** Approximate percentage of all counted method calls to be excluded in one cycle (when exceeded, exclusions will stop). */
    private int maxRatio;

    /** Minimum number of calls in last cycle that will trigger automatic exclusion of top offender methods. */
    private long minTotalCalls;

    private long minMethodRank;

    /** Last tuning cycle timestamp. */
    private long tstlast = 0L;

    private volatile List<RankItem> rankList = new ArrayList<RankItem>();

    private SymbolRegistry registry;

    private SpyRetransformer retransformer;

    private ZtxMatcherSet tracerMatcherSet;

    /** Milliseconds the tuner thread collects handed-over stats for before it processes them, see {@link #runCycle}. */
    private long drainInterval = 250;

    /** Number of queued stats that ends the collecting early. */
    private final int wakeAt;

    /** Stats queued since the last batch was taken (approximately: counted after the offer). */
    private final AtomicInteger queued = new AtomicInteger();

    /** Released when {@link #queued} reaches {@link #wakeAt}. */
    private final Semaphore wake = new Semaphore(0);

    /** Most slots of all tables in {@link #statCache} together (at most 1 MiB): enough for a batch of small ones. */
    private static final int STAT_CACHE_SLOTS = 131072;

    /** Cleared stats for reuse: {@link #process} adds, application threads poll (in {@link #exchange}). */
    private final Deque<TraceTuningStats> statCache = new ConcurrentLinkedDeque<TraceTuningStats>();

    public TracerTuner(ZorkaConfig config, SymbolRegistry registry, SpyRetransformer retransformer, ZtxMatcherSet tracerMatcherSet) {
        super("TRACER-TUNER", config.intCfg(TRACER_TUNER_QLEN_PROP, TRACER_TUNER_QLEN_DEFV), 2);

        this.wakeAt = Math.max(1, qlen / 4);
        this.registry = registry;
        this.retransformer = retransformer;
        this.tracerMatcherSet = tracerMatcherSet;

        this.rankSize = config.intCfg(TRACER_TUNER_RANKS_PROP, TRACER_TUNER_RANKS_DEFV);
        this.interval = config.intCfg(TRACER_TUNER_INTERVAL_PROP, TRACER_TUNER_INTERVAL_DEFV) * 1000000L;
        this.auto = config.boolCfg(TRACER_TUNER_AUTO_PROP, TRACER_TUNER_AUTO_DEFV);
        this.minTotalCalls = config.longCfg(TRACER_TUNER_MIN_CALLS_PROP, TRACER_TUNER_MIN_CALLS_DEFV);
        this.minMethodRank = config.longCfg(TRACER_TUNER_MIN_RANK_PROP, TRACER_TUNER_MIN_RANK_DEFV);

        this.maxRatio = config.intCfg(TRACER_TUNER_MAX_RATIO_PROP, TRACER_TUNER_MAX_RATIO_DEFV);
        this.maxItems = config.intCfg(TRACER_TUNER_MAX_ITEMS_PROP, TRACER_TUNER_MAX_ITEMS_DEFV);

        ranks = new int[1024];

        trace = log.isTraceEnabled();

        log.info("Tracer tuner: auto=" + auto + ", interval=" + interval + "ns, rankSize=" + rankSize +
                ", threshold=" + minTotalCalls + "methods/cycle" + ", ratio=" + maxRatio + "pct, mpc=" + maxItems);
    }

    private synchronized void tuningCycle() {

        log.info("Starting tuning cycle (dsize=" + ranks.length + ")");

        lastCalls = calls;

        AgentDiagnostics.inc(TUNER_CYCLES);
        AgentDiagnostics.inc(TUNER_CALLS, calls);

        calcRanks();
        clearStats();


        if (log.isDebugEnabled()) {
            log.debug("Tuner status (before exclusion): " + getStatus());
        }

        log.debug("auto=" + auto + ", lastCalls=" + lastCalls + ", minTotalCalls=" + minTotalCalls);

        if (auto && lastCalls >= minTotalCalls) {
            exclude(maxItems, false);
        }
    }

    /**
     * Excludes methods from the top of the rank list and reinstruments their classes. Only methods ranked above
     * {@code tracer.tuner.min.rank} and not excluded yet are excluded, and none that stays traced for a Probe
     * ({@link ZtxMatcherSet#isProbeTraced}). It stops after the method with which the ranks
     * of the methods excluded exceed {@code tracer.tuner.max.ratio} percent of the calls of the last cycle. The items
     * looked at leave the rank list.
     *
     * @param nitems maximum number of rank list items to look at
     * @param force  ignore {@code tracer.tuner.max.ratio}
     * @return number of methods excluded
     */
    public synchronized int exclude(int nitems, boolean force) {

        long lcur = 0;
        long lmax = force ? Long.MAX_VALUE : lastCalls * maxRatio / 100;

        log.debug("Looking for classes to exclude: lastCalls=" + lastCalls + ", lmax=" + lmax);

        int scanned = 0, excluded = 0;

        Set<String> classNames = new HashSet<String>();
        int limit = Math.min(nitems, rankList.size());
        while (scanned < limit && lcur <= lmax) {
            RankItem ri = rankList.get(scanned++);
            int mid = ri.getMid();
            SymbolicMethod cms = registry.methodDef(mid);
            if (cms != null && ri.getRank() > minMethodRank && !tracerMatcherSet.isExcluded(mid)
                    && !tracerMatcherSet.isProbeTraced(mid)) {
                String className = registry.symbolName(cms.getClassId());
                String methodName = registry.symbolName(cms.getMethodId());
                String methodSignature = registry.symbolName(cms.getSignatureId());
                log.debug("Exclusion: " + className + "|" + methodName + "|" + methodSignature);
                classNames.add(className);
                tracerMatcherSet.add(className, methodName, methodSignature);
                excluded++;
                lcur += ri.getRank();
            }
        }

        if (scanned > 0) rankList = rankList.subList(scanned, rankList.size());
        if (excluded > 0) AgentDiagnostics.inc(TUNER_EXCLUSIONS, excluded);

        if (!classNames.isEmpty()) {
            log.info("Reinstrumenting classes: " + classNames);

            retransformer.retransform(classNames);
        } else {
            log.debug("No classes to reinstrument.");
        }

        return excluded;
    }

    private synchronized void clearStats() {
        calls = 0;
        for (int i = 0; i < ranks.length; i++) {
            ranks[i] = 0;
        }
    }

    private void calcRanks() {
        KVSortingHeap heap = new KVSortingHeap(rankSize, true);

        for (int i = 0; i < ranks.length; i++) {
            int r = ranks[i];
            // Methods traced for a Probe cannot be excluded: they would only take places on the rank list.
            if (r > 0 && !tracerMatcherSet.isProbeTraced(i)) heap.add(i, r);
            if (trace) {
                log.trace(i + "| RANK: r=" + r + ": " + registry.methodXDesc(i));
            }
        }

        List<RankItem> rl = new ArrayList<RankItem>();
        for (int i = heap.next(); i > 0; i = heap.next()) {
            int r = ranks[i];
            if (!tracerMatcherSet.isExcluded(i)) {
                rl.add(new RankItem(i, r));
            }
        }

        ZorkaUtil.reverseList(rl);

        this.rankList = rl;
    }

    private synchronized void processDetails(TraceTuningStats detail) {
        if (detail.getSize() > ranks.length) {
            resize(detail.getSize());
        }

        for (int i = detail.nextUsed(0); i != -1; i = detail.nextUsed(i + 1)) {
            long l = detail.getEntry(i);
            if (l != 0) {
                int mid = (int) (l & TraceTuningStats.MID_MASK);
                if (mid >= ranks.length) resize(mid);
                ranks[mid] += (l >>> 32);
            }
        }
    }

    private synchronized void resize(int size) {
        int sz = ((size+16384) >>> 14) << 14;
        log.debug("Resizing rank table to " + sz + " items.");
        ranks = ZorkaUtil.clipArray(ranks, sz);
    }

    private synchronized void processStats(TraceTuningStats stats) {

        if (log.isDebugEnabled())
            log.debug("Processing stats: " + stats);

        calls += stats.getCalls();

        processDetails(stats);

        long tstamp = stats.getTstamp();

        if (tstamp - tstlast > interval) {
            if (tstlast != 0) {
                tuningCycle();
            }
            tstlast = tstamp;
        }

        stats.clear();
    }

    /**
     * Waits for stats, then lets more of them gather for 250 ms or until a quarter of the queue is
     * filled, and processes them all at once. Nobody waits on the queue meanwhile, so handing stats over wakes no
     * thread, except once per filled quarter.
     */
    @Override
    public void runCycle() {
        List<TraceTuningStats> batch = new ArrayList<TraceTuningStats>();
        try {
            try {
                batch.add(submitQueue.take());
                wake.tryAcquire(drainInterval, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                log.debug("Interrupted waiting for stats (stopped).");
            }
            // Before the drain: a permit released until now belongs to stats that the drain takes.
            wake.drainPermits();
            submitQueue.drainTo(batch);
            if (queued.addAndGet(-batch.size()) >= wakeAt) {
                wake.release(); // the mark was passed again before the batch was subtracted
            }
            process(batch);
        } finally {
            cycleDone();
        }
    }

    /** Called after stats were put into the queue. */
    private void countQueued() {
        if (queued.incrementAndGet() == wakeAt) {
            wake.release();
        }
    }

    @Override
    protected void process(List<TraceTuningStats> obj) {
        int room = STAT_CACHE_SLOTS;
        for (TraceTuningStats cached : statCache) {
            room -= cached.getSize();
        }

        for (TraceTuningStats stats : obj) {
            try {
                processStats(stats);
                if (stats.getSize() <= room) {
                    room -= stats.getSize();
                    statCache.addFirst(stats);
                }
            } catch (Exception e) {
                log.error("Error processing stats: " + stats, e);
            }
        }
    }

    public List<RankItem> getRankList() {
        return rankList;
    }

    public String getStatus() {
        StringBuilder sb = new StringBuilder();

        sb.append(String.format("Status: interval=%dms summary_calls=%d%n", interval/1000000, lastCalls));
        sb.append("Method call ranks (first 32 entries).\n");

        List<RankItem> lst = rankList;

        if (lst != null && !lst.isEmpty()) {
            for (int i = 0; i < Math.min(lst.size(), 32); i++) {
                RankItem itm = lst.get(i);
                sb.append(String.format("%d: R=%d %s%n", i, itm.getRank(), registry.methodXDesc(itm.getMid())));
            }
        } else {
            sb.append("N/A");
        }

        return sb.toString();
    }

    /**
     * Hands stats to the tuner and returns fresh or recycled stats for the next trace. With the queue full, a platform
     * thread waits up to 1 ms for room, a virtual thread not at all (see {@link #submit}); then the stats are dropped and
     * counted as {@code TunerDrops}. The returned stats are a fresh or recycled instance either way. The tuner thread
     * processes queued stats in batches, see {@link #runCycle}.
     */
    public TraceTuningStats exchange(TraceTuningStats stats) {

        if (stats != null) {
            if (!submit(stats)) {
                AgentDiagnostics.inc(TUNER_DROPS);
            } else if (qlen > 0) {
                countQueued();
            }
        }

        TraceTuningStats s  = statCache.pollLast();

        return s != null ? s : new TraceTuningStats();
    }

    /**
     * Hands stats back to the tuner without waiting (at the end of a trace): with the queue full they are dropped
     * and counted as {@code TunerDrops}. The caller keeps no reference to them. The tuner thread processes them
     * within 250 ms, together with those of other traces.
     */
    public void release(TraceTuningStats stats) {
        if (qlen > 0) {
            if (submitQueue.offer(stats)) {
                countQueued();
            } else {
                AgentDiagnostics.inc(TUNER_DROPS);
            }
        } else {
            process(Collections.singletonList(stats));
        }
    }

    public long getLastCalls() {
        return lastCalls;
    }
}
