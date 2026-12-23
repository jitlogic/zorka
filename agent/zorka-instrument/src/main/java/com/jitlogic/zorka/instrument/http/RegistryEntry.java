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

package com.jitlogic.zorka.instrument.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A request held by a {@link RequestRegistry}: the registry's key handles (weak references, so a held key can still
 * be collected), the time of its first registration, an age limit of its own if it has one, and the rules by which it
 * expires.
 */
abstract class RegistryEntry {

    /** Clock reading of the registry when the entry was first registered under a key; 0 when never. */
    volatile long registered;
    /** Age limit of this entry in ns, in place of the registry's timeout (an open stream's); 0: the registry's. */
    volatile long maxAge;

    /** The registry key handles in the order they were added: the first one, and a list only for further ones. */
    private Object key;
    private List<Object> moreKeys;

    /** @return true when the entry may expire by age now */
    abstract boolean expirable();

    /** @return true when the entry expires now that one of its keys was collected */
    abstract boolean lostWithKey();

    /** @return true when a full registry may drop the entry to make room for a new key (it is done) */
    boolean evictable() {
        return false;
    }

    /** Remembers a registry key handle (a weak reference), to remove it at the end. */
    synchronized void addKey(Object handle) {
        if (key == null) {
            key = handle;
        } else {
            if (moreKeys == null) {
                moreKeys = new ArrayList<Object>(2);
            }
            moreKeys.add(handle);
        }
    }

    /** Forgets one registry key handle (its referent was collected). */
    synchronized void removeKey(Object handle) {
        if (key != null && key.equals(handle)) {
            key = moreKeys != null && !moreKeys.isEmpty() ? moreKeys.remove(0) : null;
        } else if (moreKeys != null) {
            moreKeys.remove(handle);
        }
    }

    /** @return true while the entry holds any registry key handle */
    synchronized boolean hasKeys() {
        return key != null;
    }

    /** @return the registry key handles held now (a copy) */
    synchronized List<Object> keyHandles() {
        if (key == null) {
            return Collections.emptyList();
        }
        List<Object> ret = new ArrayList<Object>(moreKeys != null ? 1 + moreKeys.size() : 1);
        ret.add(key);
        if (moreKeys != null) {
            ret.addAll(moreKeys);
        }
        return ret;
    }

    /** @return the registry key handles, removed from the entry */
    synchronized List<Object> takeKeys() {
        List<Object> ret = keyHandles();
        key = null;
        moreKeys = null;
        return ret;
    }
}
