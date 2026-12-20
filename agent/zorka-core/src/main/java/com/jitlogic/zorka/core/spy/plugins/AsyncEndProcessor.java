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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/**
 * Ends the open Async Span of the object in a record field; the error is read from another field (or none). When the
 * call ended an open Async Span, its duration (ns) goes into {@code ASYNC_DURATION}.
 */
public class AsyncEndProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String keyField;
    private final String errorField;

    public AsyncEndProcessor(TracerLib tracerLib, String keyField, String errorField) {
        this.tracerLib = tracerLib;
        this.keyField = keyField;
        this.errorField = errorField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            long duration = tracerLib.asyncSpanEnd(key, errorField != null ? record.get(errorField) : null);
            if (duration >= 0) {
                record.put(Tracer.ASYNC_DURATION, duration);
            }
        }
        return record;
    }
}
