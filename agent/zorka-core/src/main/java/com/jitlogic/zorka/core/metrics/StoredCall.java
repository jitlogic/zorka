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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.core.ext.Extension;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A call metric. The in-flight count and its peak belong to the metric, not to a series: the labels of a call are
 * not known when it begins.
 */
public final class StoredCall extends StoredMetric<CallCell> implements CallMetric {

    private final AtomicLong inFlight = new AtomicLong();
    private final AtomicLong peak = new AtomicLong();
    private volatile long lastPeak;
    /** Private record field with which {@code callEnter} marks a record, one per metric. */
    private final String enterMark;

    StoredCall(MetricDefinition definition, Extension owner, int seriesMax, String seriesMaxName) {
        super(definition, owner, seriesMax, seriesMaxName);
        this.enterMark = ".METRIC_ENTER:" + definition.otelName();
    }

    /** @return the record field that marks a record as entered (its value is this metric) */
    public String enterMark() {
        return enterMark;
    }

    @Override
    CallCell newCell() {
        return new CallCell();
    }

    @Override
    public void record(long durationNanos, String errorType, String... labelValues) {
        CallCell cell = cell(labelValues, errorType);
        if (cell != null) {
            cell.record(durationNanos);
        }
    }

    @Override
    public void setTotals(long count, long sumNanos, String... labelValues) {
        CallCell cell = cell(labelValues, null);
        if (cell != null && !isOverflow(cell)) { // cumulative totals cannot be summed into the overflow series
            cell.setTotals(count, sumNanos);
        }
    }

    /** A call begins: raises the in-flight count and, when needed, the peak. */
    public void enter() {
        raisePeak(inFlight.incrementAndGet());
    }

    private void raisePeak(long n) {
        long p = peak.get();
        while (n > p && !peak.compareAndSet(p, n)) {
            p = peak.get();
        }
    }

    /** A call that began with {@link #enter()} ends. */
    public void exit() {
        inFlight.decrementAndGet();
    }

    /** @return calls in flight now */
    public long inFlight() {
        return inFlight.get();
    }

    /** @return the peak number of calls in flight in the last interval, as of the last roll */
    public long lastIntervalPeak() {
        return lastPeak;
    }

    @Override
    void rollInterval() {
        for (CallCell cell : cells()) {
            cell.roll();
        }
        lastPeak = peak.getAndSet(inFlight.get());
        raisePeak(inFlight.get()); // a call that began between the two reads is in the new interval's peak
    }
}
