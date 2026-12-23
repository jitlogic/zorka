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

package com.jitlogic.zorka.common.tracedata;

import java.io.IOException;
import java.io.Serializable;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Attributes and children of a {@link TraceRecord}: plain arrays instead of collections, as every open method call of
 * a parked request holds one. Most records have neither and hold no such object.
 */
final class TraceRecordDetails implements Serializable {

    private TraceRecord[] children;
    private int numChildren;

    /** Attribute ids in the order they were first set, looked up by a scan. */
    private int[] keys;

    /** Attribute values in the order of {@link #keys}. */
    private Object[] values;

    private int numAttrs;


    int numChildren() {
        return numChildren;
    }

    TraceRecord child(int i) {
        return children[i];
    }

    void addChild(TraceRecord child) {
        if (children == null) {
            children = new TraceRecord[2];
        } else if (numChildren == children.length) {
            children = Arrays.copyOf(children, numChildren * 2);
        }
        children[numChildren++] = child;
    }


    int numAttrs() {
        return numAttrs;
    }

    private int indexOf(int attrId) {
        for (int i = 0; i < numAttrs; i++) {
            if (keys[i] == attrId) {
                return i;
            }
        }
        return -1;
    }

    boolean hasAttr(int attrId) {
        return indexOf(attrId) >= 0;
    }

    Object attr(int attrId) {
        int i = indexOf(attrId);
        return i >= 0 ? values[i] : null;
    }

    void setAttr(int attrId, Object value) {
        int i = indexOf(attrId);
        if (i >= 0) {
            values[i] = value;
            return;
        }
        if (keys == null) {
            keys = new int[4];
            values = new Object[4];
        } else if (numAttrs == keys.length) {
            keys = Arrays.copyOf(keys, numAttrs * 2);
            values = Arrays.copyOf(values, numAttrs * 2);
        }
        keys[numAttrs] = attrId;
        values[numAttrs++] = value;
    }

    /** @return a copy with the attribute ids the checker answers; this object stays as it is */
    TraceRecordDetails checked(MetadataChecker checker, TraceRecord owner) throws IOException {
        TraceRecordDetails d = new TraceRecordDetails();
        d.children = children;
        d.numChildren = numChildren;
        for (Map.Entry<Integer, Object> e : attrs().entrySet()) {
            d.setAttr(checker.checkSymbol(e.getKey(), owner), e.getValue());
        }
        return d;
    }


    /** @return live view of the children */
    List<TraceRecord> children() {
        return new AbstractList<TraceRecord>() {
            @Override
            public TraceRecord get(int i) {
                if (i < 0 || i >= numChildren) {
                    throw new IndexOutOfBoundsException("child " + i + " of " + numChildren);
                }
                return children[i];
            }

            @Override
            public int size() {
                return numChildren;
            }
        };
    }

    /** @return live, read-only view of the attributes, in the order they were first set */
    Map<Integer, Object> attrs() {
        return new AbstractMap<Integer, Object>() {
            @Override
            public Object get(Object key) {
                return key instanceof Integer ? attr((Integer) key) : null;
            }

            @Override
            public boolean containsKey(Object key) {
                return key instanceof Integer && hasAttr((Integer) key);
            }

            @Override
            public Set<Entry<Integer, Object>> entrySet() {
                return new AbstractSet<Entry<Integer, Object>>() {
                    @Override
                    public Iterator<Entry<Integer, Object>> iterator() {
                        return new AttrIterator();
                    }

                    @Override
                    public int size() {
                        return numAttrs;
                    }
                };
            }
        };
    }

    /** Iterates over the attributes in the arrays, as they were when it was created. */
    private final class AttrIterator implements Iterator<Map.Entry<Integer, Object>> {
        private final int[] ids = keys;
        private final Object[] vals = values;
        private final int size = numAttrs;
        private int next;

        @Override
        public boolean hasNext() {
            return next < size;
        }

        @Override
        public Map.Entry<Integer, Object> next() {
            if (next >= size) {
                throw new NoSuchElementException();
            }
            int i = next++;
            return new AbstractMap.SimpleImmutableEntry<Integer, Object>(ids[i], vals[i]);
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException();
        }
    }
}
