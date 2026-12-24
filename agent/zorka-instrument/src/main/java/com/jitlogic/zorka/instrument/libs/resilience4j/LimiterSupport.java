/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * What the Probes of Resilience4j's classes share: the name of an object and the processor that tracks it under that
 * name, and for the limiters ({@link BulkheadProbes}, {@link RateLimiterProbes}) the processor of a decision.
 * Nothing is kept of a call.
 */
final class LimiterSupport {

    static final String THIS = "THIS";
    /** The object to track. */
    static final String NAMED = "NAMED";
    /** What the hooked method answered. */
    static final String RESULT = "RESULT";

    private static final String PERMITTED = "permitted";
    private static final String REJECTED = "rejected";

    private LimiterSupport() {
    }

    /** @return the {@code name} of a library object; null when it has none, and nothing is recorded of it */
    static String nameOf(Dyn dyn, Object object) {
        Object name = object != null ? dyn.get(object, "name") : null;
        return name instanceof String && !((String) name).isEmpty() ? (String) name : null;
    }

    /** For a constructor: the object of {@code THIS} to track, under its name; one without a name is left out. */
    static SpyProcessor named(Dyn dyn, String nameLabel) {
        return rec -> {
            Object limiter = rec.get(THIS);
            String name = nameOf(dyn, limiter);
            if (name != null) {
                rec.put(NAMED, limiter);
                rec.put(nameLabel, name);
            }
            return rec;
        };
    }

    /**
     * The name and the outcome of one decision, from the answer in {@code RESULT}: a {@code boolean}, or the time to
     * wait of a reservation, negative when there is none.
     */
    static SpyProcessor decided(Dyn dyn, String nameLabel, String outcomeLabel) {
        return rec -> {
            Object result = rec.get(RESULT);
            Boolean permitted = result instanceof Boolean ? (Boolean) result
                : result instanceof Number ? ((Number) result).longValue() >= 0 : null;
            String name = permitted != null ? nameOf(dyn, rec.get(THIS)) : null;
            if (name != null) {
                rec.put(nameLabel, name);
                rec.put(outcomeLabel, permitted ? PERMITTED : REJECTED);
            }
            return rec;
        };
    }
}
