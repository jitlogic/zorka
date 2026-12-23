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
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/**
 * Begins an Async Span of an inbound call keyed by the object in a record field, continuing the trace context of the
 * carrier in another record field.
 */
public class AsyncBeginFromProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final RecordTemplate traceType;
    private final String keyField;
    private final String carrierField;
    private final CarrierAccess access;
    private final int spanKind;

    public AsyncBeginFromProcessor(TracerLib tracerLib, String traceType, String keyField, String carrierField,
                                   CarrierAccess access, int spanKind) {
        this.tracerLib = tracerLib;
        this.traceType = RecordTemplate.of(traceType);
        this.keyField = keyField;
        this.carrierField = carrierField;
        this.access = access;
        this.spanKind = spanKind;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            tracerLib.asyncSpanBeginFrom(traceType.render(record), key,
                    carrierField != null ? record.get(carrierField) : null, access, (SpyContext) record.get(".CTX"),
                    spanKind);
        }
        return record;
    }
}
