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

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * The agent's own symbol registry: answers like {@link SymbolRegistry}, but keeps names and method definitions in
 * arrays indexed by id, so a registered method costs 13 to 23 bytes and no object, a symbol only its name. Ids are
 * given out here, one after another; it must not be filled with ids from the wire, as an id sizes the arrays.
 * <p/>
 * Lookups of known entries take no lock. Adding an entry is {@code synchronized}: the array element is written first,
 * then the id is published (index slot), so whoever finds an id also finds its name or definition.
 */
public class AgentSymbolRegistry extends SymbolRegistry {

    /** Set in every present method definition; the three ids take the 63 bits below. */
    private static final long PRESENT = Long.MIN_VALUE;

    private static final int INITIAL_SIZE = 1024;

    /** Symbol names by symbol id. */
    private volatile String[] names = new String[INITIAL_SIZE];

    /**
     * Open-addressing index of symbol ids by name, id + 1 in a slot, 0 for a free one. A power of two long and at most
     * 3/4 full.
     */
    private volatile AtomicIntegerArray symbolIndex = new AtomicIntegerArray(2 * INITIAL_SIZE);

    /** Used slots of the symbol index. */
    private int symbolsIndexed;

    /** Method definitions ({@link SymbolicMethod#mdef()} and {@link #PRESENT}) by method id, 0 for none. */
    private volatile long[] defs = new long[INITIAL_SIZE];

    /**
     * Open-addressing index of method ids by definition, built and read like {@link #symbolIndex}: change both.
     */
    private volatile AtomicIntegerArray methodIndex = new AtomicIntegerArray(2 * INITIAL_SIZE);

    /** Used slots of the method index. */
    private int methodsIndexed;

    @Override
    public int symbolId(String symbol) {
        if (symbol == null) {
            return 0;
        }
        int id = findSymbol(symbol);
        return id >= 0 ? id : addSymbol(symbol);
    }

    /** @return id of the symbol, -1 when there is none (certain only under the lock) */
    private int findSymbol(String symbol) {
        AtomicIntegerArray ix = symbolIndex;
        int id = ix.get(symbolSlot(ix, symbol)) - 1;
        // a free slot may have been taken for another symbol since
        return id >= 0 && symbol.equals(names[id]) ? id : -1;
    }

    /** @return the slot that holds this symbol, else the free slot where it belongs */
    private int symbolSlot(AtomicIntegerArray ix, String symbol) {
        int mask = ix.length() - 1;
        int i = hash(symbol.hashCode()) & mask;
        // the names are read after the slot: they include the one of the symbol found in it
        for (int entry = ix.get(i); entry != 0 && !symbol.equals(names[entry - 1]); entry = ix.get(i)) {
            i = (i + 1) & mask;
        }
        return i;
    }

    private synchronized int addSymbol(String symbol) {
        int id = findSymbol(symbol);
        if (id < 0) {
            id = lastSymbolId.get() + 1;
            putSymbol(id, symbol);
        }
        return id;
    }

    @Override
    public synchronized void putSymbol(int symbolId, String symbol) {
        if (symbol == null) {
            throw new NullPointerException("symbol");
        }
        String[] n = names;
        if (symbolId >= n.length) {
            n = Arrays.copyOf(n, grown(n.length, symbolId));
        }
        n[symbolId] = symbol;
        names = n;

        AtomicIntegerArray ix = symbolIndex;
        int slot = symbolSlot(ix, symbol);
        if (ix.get(slot) == 0 && ++symbolsIndexed > ix.length() / 4 * 3) {
            symbolIndex = ix = reindexedSymbols(ix);
            slot = symbolSlot(ix, symbol);
        }
        ix.set(slot, symbolId + 1);

        if (symbolId > lastSymbolId.get()) {
            lastSymbolId.set(symbolId);
        }
    }

    private AtomicIntegerArray reindexedSymbols(AtomicIntegerArray old) {
        AtomicIntegerArray ix = new AtomicIntegerArray(old.length() * 2);
        for (int i = 0; i < old.length(); i++) {
            int entry = old.get(i);
            if (entry != 0) {
                ix.set(symbolSlot(ix, names[entry - 1]), entry);
            }
        }
        return ix;
    }

    @Override
    public String symbolName(int symbolId) {
        if (symbolId == 0) {
            return "<null>";
        }
        String name = name(symbolId);
        return name != null ? name : "<?>";
    }

    @Override
    public boolean hasSymbol(int symbolId) {
        return name(symbolId) != null;
    }

    private String name(int symbolId) {
        String[] n = names;
        return symbolId >= 0 && symbolId < n.length ? n[symbolId] : null;
    }

    /** @return number of symbols */
    public synchronized int size() {
        return symbolsIndexed;
    }

    @Override
    public int methodId(SymbolicMethod sm) {
        long def = sm.mdef() | PRESENT;
        int id = findMethod(def);
        return id >= 0 ? id : addMethod(def);
    }

    /** @return id of the method with this definition, -1 when there is none (certain only under the lock) */
    private int findMethod(long def) {
        AtomicIntegerArray ix = methodIndex;
        int id = ix.get(methodSlot(ix, def)) - 1;
        // a free slot may have been taken for another method since
        return id >= 0 && defs[id] == def ? id : -1;
    }

    /** @return the slot that holds a method with this definition, else the free slot where it belongs */
    private int methodSlot(AtomicIntegerArray ix, long def) {
        int mask = ix.length() - 1;
        int i = hash(def) & mask;
        // the definitions are read after the slot: they include the one of the method found in it
        for (int entry = ix.get(i); entry != 0 && defs[entry - 1] != def; entry = ix.get(i)) {
            i = (i + 1) & mask;
        }
        return i;
    }

    private static int hash(long def) {
        long h = def * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32));
    }

    private synchronized int addMethod(long def) {
        int id = findMethod(def);
        if (id < 0) {
            id = lastMethodId.get() + 1;
            putMethod(id, def);
        }
        return id;
    }

    @Override
    public void putMethod(int methodId, int className, int methodName, int methodSignature) {
        putMethod(methodId, new SymbolicMethod(className, methodName, methodSignature).mdef() | PRESENT);
    }

    /** Gives a method id its definition. A redefined id is no longer found by its old definition. */
    private synchronized void putMethod(int methodId, long def) {
        long[] d = defs;
        if (methodId >= d.length) {
            d = Arrays.copyOf(d, grown(d.length, methodId));
        }
        d[methodId] = def;
        defs = d;

        AtomicIntegerArray ix = methodIndex;
        int slot = methodSlot(ix, def);
        if (ix.get(slot) == 0 && ++methodsIndexed > ix.length() / 4 * 3) {
            methodIndex = ix = reindexedMethods(ix);
            slot = methodSlot(ix, def);
        }
        ix.set(slot, methodId + 1);

        if (methodId > lastMethodId.get()) {
            lastMethodId.set(methodId);
        }
    }

    private AtomicIntegerArray reindexedMethods(AtomicIntegerArray old) {
        AtomicIntegerArray ix = new AtomicIntegerArray(old.length() * 2);
        for (int i = 0; i < old.length(); i++) {
            int entry = old.get(i);
            if (entry != 0) {
                ix.set(methodSlot(ix, defs[entry - 1]), entry);
            }
        }
        return ix;
    }

    @Override
    public SymbolicMethod methodDef(int methodId) {
        long def = def(methodId);
        return def != 0 ? new SymbolicMethod(def) : null;
    }

    @Override
    public boolean hasMethod(int methodId) {
        return def(methodId) != 0;
    }

    private long def(int methodId) {
        long[] d = defs;
        return methodId >= 0 && methodId < d.length ? d[methodId] : 0;
    }

    /** @return a length above {@code id}, a half more than {@code length} at least */
    private static int grown(int length, int id) {
        return Math.max(length + (length >> 1), id + 1);
    }
}
