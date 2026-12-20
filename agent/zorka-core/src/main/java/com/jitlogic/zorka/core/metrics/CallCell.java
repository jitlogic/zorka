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
package com.jitlogic.zorka.core.metrics;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Values of one series of a call metric: call count, total nanoseconds, one counter per bucket bound and the longest
 * call. The total is kept as whole microseconds plus a sub-microsecond rest (both exact integer sums), so it cannot
 * wrap in practice. Lock free: every update is a {@code LongAdder}, a CAS or, for cumulative series, one volatile write
 * of an immutable snapshot. All durations enter through {@link #record(long)},
 * which sees the raw nanoseconds (the seam of the latency histograms: bounds and bucket choice go there).
 */
public final class CallCell {

    private static final double[] BOUNDS = {Double.POSITIVE_INFINITY};

    /** Count and sum of a cumulative series, replaced as a whole so that a reader never sees a half-set pair. */
    private static final class Totals {
        final long count;
        final long sumNanos;

        Totals(long count, long sumNanos) {
            this.count = count;
            this.sumNanos = sumNanos;
        }
    }

    private final LongAdder count = new LongAdder();
    private final LongAdder sumMicros = new LongAdder();
    private final LongAdder sumNanoRest = new LongAdder();
    private final LongAdder[] buckets = {new LongAdder()};
    private final AtomicLong max = new AtomicLong();
    private volatile long lastMax;
    private volatile Totals totals; // null: the series is fed by record()

    void record(long nanos) {
        count.increment();
        sumMicros.add(nanos / 1000);
        sumNanoRest.add(nanos % 1000);
        buckets[0].increment();
        long m = max.get();
        while (nanos > m && !max.compareAndSet(m, nanos)) {
            m = max.get();
        }
    }

    /**
     * Replaces count and sum (cumulative source) with one volatile write, so a concurrent reader sees either the old
     * or the new value, never a reset one. Not to be mixed with {@code record} on one series: once totals are set,
     * the accessors report them and ignore what {@code record} added.
     */
    void setTotals(long totalCount, long totalNanos) {
        totals = new Totals(totalCount, totalNanos);
    }

    void roll() {
        lastMax = max.getAndSet(0);
    }

    public long count() {
        Totals t = totals;
        return t != null ? t.count : count.sum();
    }

    /** @return total call time (ns); a {@code double}, because the exact sum may exceed {@code Long.MAX_VALUE} */
    public double sumNanos() {
        Totals t = totals;
        return t != null ? (double) t.sumNanos : sumMicros.sum() * 1000.0 + sumNanoRest.sum();
    }

    /** @return upper bounds of the buckets in ascending order, the last one {@code +Inf} (today the only one) */
    public double[] bounds() {
        return BOUNDS.clone();
    }

    /** @return number of calls counted in the bucket of that index (not cumulative) */
    public long bucket(int index) {
        Totals t = totals;
        if (t != null) { // a cumulative source has no per-bucket counts: all calls are in the +Inf bucket
            return index == BOUNDS.length - 1 ? t.count : 0;
        }
        return buckets[index].sum();
    }

    /** @return the longest call (ns) since the last {@link MetricStore#rollInterval()} */
    public long max() {
        return max.get();
    }

    /** @return the longest call (ns) of the interval that ended at the last {@link MetricStore#rollInterval()} */
    public long lastMax() {
        return lastMax;
    }
}
