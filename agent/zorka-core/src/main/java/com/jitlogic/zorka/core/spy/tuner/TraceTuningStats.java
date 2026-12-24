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
 * (rehashing) up to {@link #STATS_SIZE} when a mid finds no free or own slot within {@link #IMAX} probes; the first
 * table, which every parked request holds, takes an int per slot while mids and ranks fit, and doubles only when nearly
 * full. Only at the maximum size are entries replaced and misses counted.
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

    /** A slot of {@link #small}: the mid in the low bits, the rank above. */
    private static final int SMALL_MID_BITS = 20;
    private static final int SMALL_MID_MASK = (1 << SMALL_MID_BITS) - 1;
    private static final int SMALL_RANK_MAX = (1 << (32 - SMALL_MID_BITS)) - 1;

    private static final int SMALL_MASK = INITIAL_SIZE - 1;

    /**
     * Probes in {@link #small}. The distance grows by one with each probe (offsets 0, 1, 3, 6, …): the way stays short
     * in a table 7/8 full, where the neighbouring mids of a class pile up under linear probing. So it is hardly ever
     * given up before that; the last few slots are not worth the probes they cost.
     */
    private static final int SMALL_PROBES = 32;

    /**
     * The table while it has its initial size and all mids and ranks fit into an int; then null and replaced by
     * {@link #stats}, which is probed linearly.
     */
    private int[] small;

    /** The table, the mid in the low half of a slot and the rank in the high one; null while there is a small one. */
    private long[] stats;

    private int mask;

    /** Slots of {@link #small} taken since the last {@link #clear}, a bit each; see {@link #nextUsed}. */
    private long smallUsed;

    /** As {@link #smallUsed}, for {@link #stats}: slot {@code n} is bit {@code n & 63} of word {@code n >>> 6}. */
    private long[] statsUsed;

    public TraceTuningStats() {
        this.small = new int[INITIAL_SIZE];
        this.mask = INITIAL_SIZE - 1;
    }

    /**
     * Clears ranks, calls, timestamp and miss counters, so a recycled object starts a new exchange period like a
     * fresh one; the table keeps its current size. Costs time by the slots used, not by the size.
     */
    public void clear() {
        tstamp = calls = 0;
        misses0 = misses1 = misses2 = 0;
        for (int slot = nextUsed(0); slot != -1; slot = nextUsed(slot + 1)) {
            if (small != null) {
                small[slot] = 0;
            } else {
                stats[slot] = 0;
            }
        }
        if (small != null) {
            smallUsed = 0;
        } else {
            Arrays.fill(statsUsed, 0L);
        }
    }

    /**
     * Next slot, from {@code from} on, that was taken since the last {@link #clear}: every slot with an entry is among
     * them. A slot freed by a penalty is still reported; its entry reads 0.
     *
     * @return slot number, -1 when there is none
     */
    public int nextUsed(int from) {
        if (from > mask) return -1;
        long rest = -1L << from; // the shift takes the low 6 bits
        if (small != null) {
            long w = smallUsed & rest;
            return w != 0 ? Long.numberOfTrailingZeros(w) : -1;
        }
        int i = from >>> 6;
        long w = statsUsed[i] & rest;
        while (w == 0) {
            if (++i == statsUsed.length) return -1;
            w = statsUsed[i];
        }
        return (i << 6) + Long.numberOfTrailingZeros(w);
    }

    /** Current table size (number of slots). */
    public int getSize() {
        return mask + 1;
    }

    /** @return content of a slot: the rank in the high half, the mid in the low one, 0 when it is free */
    public long getEntry(int slot) {
        if (small != null) {
            int s = small[slot];
            return (long) (s >>> SMALL_MID_BITS) << 32 | (s & SMALL_MID_MASK);
        }
        return stats[slot];
    }

    /** Runs on the return of every short traced call: each kind of table has its own loop over a local array. */
    public boolean markRank(int mid, int delta) {

        // Mid 0 marks a free slot: a rank stored under it would pass to the next mid that takes the slot.
        if (mid == 0) return true;

        int[] t = small;
        if (t != null) {
            int size = INITIAL_SIZE * 2;
            for (int i = 1, x = mid & SMALL_MASK; i <= SMALL_PROBES; x = (x + i++) & SMALL_MASK) {
                int s = t[x];
                int m = s & SMALL_MID_MASK;
                if (m == mid || m == 0) {
                    long v = (long) (s >>> SMALL_MID_BITS) + delta;
                    if (v <= 0) {
                        t[x] = 0;
                        return true;
                    }
                    if (v <= SMALL_RANK_MAX && (mid & ~SMALL_MID_MASK) == 0) {
                        if (m == 0) smallUsed |= 1L << x;
                        t[x] = (int) v << SMALL_MID_BITS | mid;
                        return true;
                    }
                    size = INITIAL_SIZE; // there is room, but not in an int
                    break;
                }
            }
            if (delta <= 0) return true; // as below
            resize(size);
        }

        for (;;) {
            long[] ls = stats;
            int m = mask;

            for (int i = 0; i < IMAX; i++) {
                int x1 = (mid+i) & m;
                long s1 = ls[x1];
                long m1 = s1 & MID_MASK;
                if (m1 == 0 || m1 == mid) {
                    long v1 = (s1 >>> 32) + delta;
                    if (m1 == 0 && v1 > 0) statsUsed[x1 >>> 6] |= 1L << x1;
                    ls[x1] = v1 > 0 ? v1 << 32 | mid : 0;
                    return true;
                }
            }

            if (m + 1 >= STATS_SIZE) break;

            // A penalty for a mid that has no slot would store nothing: no reason to grow for it.
            if (delta <= 0) return true;

            resize((m + 1) * 2);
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
        if (small != null) {
            for (int i = 1, x = mid & SMALL_MASK; i <= SMALL_PROBES; x = (x + i++) & SMALL_MASK) {
                if ((small[x] & SMALL_MID_MASK) == mid) {
                    return small[x] >>> SMALL_MID_BITS;
                }
            }
            return 0;
        }
        for (int i = 0; i < IMAX; i++) {
            long s1 = stats[(mid+i) & mask];
            if ((s1 & MID_MASK) == mid) {
                return s1 >>> 32;
            }
        }
        return 0;
    }

    /**
     * Reinserts every entry into a table of longs with {@code size} slots and marks them as used. An entry that finds
     * no slot within {@link #IMAX} probes doubles the table again; at {@link #STATS_SIZE} such an entry is dropped.
     */
    private void resize(int size) {
        long[] ns = rehash(size);
        while (ns == null) {
            size *= 2;
            ns = rehash(size);
        }
        stats = ns;
        small = null;
        mask = size - 1;
    }

    private long[] rehash(int size) {
        long[] ns = new long[size];
        long[] used = new long[size >>> 6];
        int m = size - 1;
        for (int slot = nextUsed(0); slot != -1; slot = nextUsed(slot + 1)) {
            long s = getEntry(slot);
            if (s == 0) continue;
            int x0 = (int) (s & MID_MASK) & m;
            boolean placed = false;
            for (int i = 0; i < IMAX; i++) {
                int x1 = (x0+i) & m;
                if (ns[x1] == 0) {
                    ns[x1] = s;
                    used[x1 >>> 6] |= 1L << x1;
                    placed = true;
                    break;
                }
            }
            if (!placed && size < STATS_SIZE) {
                return null;
            }
        }
        statsUsed = used;
        return ns;
    }

    @Override
    public String toString() {
        int used = 0;

        for (int i = 0; i <= mask; i++)
            if (getEntry(i) != 0) used++;

        return "TS: " + "tid=" + threadId + " calls=" + calls + " size=" + getSize() + " used=" + used +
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
