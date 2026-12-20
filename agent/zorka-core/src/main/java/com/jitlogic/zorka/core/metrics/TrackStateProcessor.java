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

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/**
 * Tracks the object of a record field in a {@link StateGaugeSet}: only enqueues it, reads no getter. A record without
 * the object is passed on unchanged. Never throws, takes no lock.
 *
 * @see Spy#trackState
 */
public final class TrackStateProcessor implements SpyProcessor {

    private final StateGaugeSet set;
    private final String objField;
    private final String instanceField;

    public TrackStateProcessor(StateGaugeSet set, String objField, String instanceField) {
        this.set = set;
        this.objField = objField;
        this.instanceField = instanceField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        try {
            Object obj = record.get(objField);
            if (obj != null) {
                set.enqueue(obj, instanceField != null ? record.get(instanceField) : null);
            }
        } catch (Throwable e) {
            // never into the application
        }
        return record;
    }
}
