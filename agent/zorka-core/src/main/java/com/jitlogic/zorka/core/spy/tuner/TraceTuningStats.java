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

import java.util.Arrays;

/**
 * Per-thread method call ranks: an open-addressing table that starts at {@link #INITIAL_SIZE} slots and doubles
 * (rehashing) up to {@link #STATS_SIZE} when a mid finds no free or own slot within {@link #IMAX} probes. Only at the
 * maximum size are entries replaced and misses counted.
 */
public class TraceTuningStats {

    /** Initial table size. */
    public static final int INITIAL_SIZE = 64;

    /** Maximum table size. */
    public static final int STATS_SIZE = 2048;
    public static final int STATS_MASK = STATS_SIZE-1;

    public static final long MID_MASK = 0x00000000FFFFFFFFL;

    public static final long XCL_MIN1 = 6;
    public static final long XCL_MIN2 = 24;

    public static final int IMAX = 24;

    public static final long MMAX = 16;

    private long threadId;
    private long tstamp;
    private long calls;

    private int misses0 = 0;
    private int misses1 = 0;
    private int misses2 = 0;

    private long[] stats;

    private int mask;

    public TraceTuningStats() {
        this.stats = new long[INITIAL_SIZE];
        this.mask = INITIAL_SIZE - 1;
    }

    /**
     * Clears ranks, calls, timestamp and miss counters, so a recycled object starts a new exchange period like a
     * fresh one; the table keeps its current size.
     */
    public void clear() {
        tstamp = calls = 0;
        misses0 = misses1 = misses2 = 0;
        Arrays.fill(stats, 0L);
    }

    /** Current table size (number of slots). */
    public int getSize() {
        return stats.length;
    }

    public long[] getStats() {
        return stats;
    }

    public boolean markRank(int mid, int delta) {

        for (;;) {
            int x0 = mid & mask;

            for (int i = 0; i < IMAX; i++) {
                int x1 = (x0+i) & mask;
                long s1 = stats[x1];
                long m1 = s1 & MID_MASK;
                if (m1 == 0 || m1 == mid) {
                    long v1 = (s1 >>> 32) + delta;
                    stats[x1] = v1 > 0 ? ((v1 << 32) | mid) : 0;
                    return true;

                }
            }

            if (stats.length >= STATS_SIZE) break;

            // A penalty for a mid that has no slot would store nothing: no reason to grow for it.
            if (delta <= 0) return true;

            grow();
        }

        int x0 = mid & STATS_MASK;

        misses0++;
        if (delta <= 0) return true;

        for (int i = 0; i < IMAX; i++) {
            int x1 = (x0+i) & STATS_MASK;
            long s1 = stats[x1];
            long v1 = s1 >>> 32;
            if (v1 < XCL_MIN1) {
                stats[x1] = ((v1 + delta) << 32) | mid;
                return true;
            }
        }

        misses1++;

        for (int i = 0; i < IMAX; i++) {
            int x1 = (x0+i) & STATS_MASK;
            long s1 = stats[x1];
            long v1 = s1 >>> 32;
            if (v1 < XCL_MIN2) {
                stats[x1] = ((v1 + delta) << 32) | mid;
                return true;
            }
        }

        misses2++;

        return misses2 < MMAX;
    }

    /** Rank of {@code mid} (found by probing), or 0 if it has none. */
    public long getRank(int mid) {
        int x0 = mid & mask;
        for (int i = 0; i < IMAX; i++) {
            long s1 = stats[(x0+i) & mask];
            if ((s1 & MID_MASK) == mid) {
                return s1 >>> 32;
            }
        }
        return 0;
    }

    /**
     * Doubles the table and reinserts every entry. An entry that finds no slot within {@link #IMAX} probes doubles
     * the table again; at {@link #STATS_SIZE} such an entry is dropped.
     */
    private void grow() {
        long[] ns = null;
        for (int size = stats.length * 2; ns == null; size *= 2) {
            ns = rehash(stats, size);
        }
        stats = ns;
        mask = ns.length - 1;
    }

    private static long[] rehash(long[] old, int size) {
        long[] ns = new long[size];
        int m = size - 1;
        for (long s : old) {
            if (s == 0) continue;
            int x0 = (int) (s & MID_MASK) & m;
            boolean placed = false;
            for (int i = 0; i < IMAX; i++) {
                int x1 = (x0+i) & m;
                if (ns[x1] == 0) {
                    ns[x1] = s;
                    placed = true;
                    break;
                }
            }
            if (!placed && size < STATS_SIZE) {
                return null;
            }
        }
        return ns;
    }

    @Override
    public String toString() {
        int used = 0;

        for (int i = 0; i < stats.length; i++)
            if (stats[i] != 0) used++;

        return "TS: " + "tid=" + threadId + " calls=" + calls + " size=" + stats.length + " used=" + used +
                " misses.0=" + misses0 + " misses.1=" + misses1 + " misses.2=" + misses2 + ")";
    }

    public long getThreadId() {
        return threadId;
    }

    public void setThreadId(long threadId) {
        this.threadId = threadId;
    }

    public long getTstamp() {
        return tstamp;
    }

    public void setTstamp(long tstamp) {
        this.tstamp = tstamp;
    }

    public long getCalls() {
        return calls;
    }

    public void setCalls(long calls) {
        this.calls = calls;
    }

    public int getMisses0() {
        return misses0;
    }

    public int getMisses1() {
        return misses1;
    }

    public int getMisses2() {
        return misses2;
    }

}
