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

/**
 * Set of names that keeps only a 64-bit hash of each, 11 to 22 bytes, instead of the strings. Two of 100,000 names
 * share a hash with a probability below 1 in a billion. Not thread safe.
 */
final class NameHashSet {

    private static final int INITIAL_SIZE = 64;

    /** Open-addressing table of hashes, 0 in a free slot. A power of two long and at most 3/4 full. */
    private long[] hashes = new long[INITIAL_SIZE];

    private int size;

    /** Adds a name of one or more parts. */
    void add(String... name) {
        long h = hash(name);
        int slot = slot(hashes, h);
        if (hashes[slot] != 0) {
            return;
        }
        hashes[slot] = h;
        if (++size > hashes.length / 4 * 3) {
            long[] grown = new long[hashes.length * 2];
            for (long old : hashes) {
                if (old != 0) {
                    grown[slot(grown, old)] = old;
                }
            }
            hashes = grown;
        }
    }

    boolean contains(String... name) {
        return hashes[slot(hashes, hash(name))] != 0;
    }

    void clear() {
        hashes = new long[INITIAL_SIZE];
        size = 0;
    }

    /** @return the slot that holds this hash, else the free slot where it belongs */
    private static int slot(long[] table, long h) {
        int i = (int) h & (table.length - 1);
        while (table[i] != 0 && table[i] != h) {
            i = (i + 1) & (table.length - 1);
        }
        return i;
    }

    /** FNV-1a over the characters and an end mark of each part, then the finalizer of MurmurHash3; never 0. */
    private static long hash(String... name) {
        long h = 0xCBF29CE484222325L;
        for (String part : name) {
            for (int i = 0; i < part.length(); i++) {
                h = (h ^ part.charAt(i)) * 0x100000001B3L;
            }
            h = (h ^ 0x10000) * 0x100000001B3L;
        }
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h != 0 ? h : 1;
    }
}
