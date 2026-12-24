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
package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The Spring Data template operation the current thread is in, for {@code spring.data.operation}. A Module has a slot
 * of its own, so that the requests of another store made inside a template call do not get its operation. The Probe
 * that fills the slot has a re-entry guard: it runs for the outermost call only, so a nested call keeps the outer
 * operation and the end empties the slot.
 */
public final class TemplateSlot {

    /** Every template method but getters; the first letter keeps constructors out. */
    private static final String TEMPLATE_METHODS = "~(?!get|is)[a-zA-Z].*";

    private final ThreadLocal<String> current = new ThreadLocal<String>();

    /** @return matcher of every method but getters in the implementations of a template interface */
    public static SpyMatcher methods(Spy spy, String interfaceName) {
        return spy.byAnyInterfaceAndMethod(interfaceName, TEMPLATE_METHODS);
    }

    /** At the entry of a template method: takes the operation from a record field, when it holds a String. */
    public SpyProcessor enter(String field) {
        return rec -> {
            Object operation = rec.get(field);
            if (operation instanceof String) {
                set((String) operation);
            }
            return rec;
        };
    }

    /** At the return or error of a template method: empties the slot. */
    public SpyProcessor leave() {
        return rec -> {
            current.remove();
            return rec;
        };
    }

    /** Keeps the operation for this thread; null is ignored. */
    public void set(String operation) {
        if (operation != null) {
            current.set(operation);
        }
    }

    /** @return the operation this thread is in, or null */
    public String get() {
        return current.get();
    }
}
