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

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/**
 * Writes the own trace context of the open Async Span of the object in a record field into the carrier in another
 * record field, and sets the Span's {@code span.kind}.
 */
public class AsyncInjectProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String keyField;
    private final int spanKind;
    private final String carrierField;
    private final CarrierAccess access;

    public AsyncInjectProcessor(TracerLib tracerLib, String keyField, int spanKind, String carrierField,
                                CarrierAccess access) {
        this.tracerLib = tracerLib;
        this.keyField = keyField;
        this.spanKind = spanKind;
        this.carrierField = carrierField;
        this.access = access;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            tracerLib.asyncSpanInject(key, spanKind, carrierField != null ? record.get(carrierField) : null, access);
        }
        return record;
    }
}
