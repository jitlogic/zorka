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
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/**
 * Begins an Async Span keyed by the object in one record field, as a child of the context bound to the object in
 * another one (without such a context: as {@link AsyncBeginProcessor}), shown as a Span of the Probe's method. Never
 * wraps or replaces anything of the application.
 */
public class AsyncBeginInProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final RecordTemplate traceType;
    private final String keyField;
    private final String contextKeyField;

    public AsyncBeginInProcessor(TracerLib tracerLib, String traceType, String keyField, String contextKeyField) {
        this.tracerLib = tracerLib;
        this.traceType = RecordTemplate.of(traceType);
        this.keyField = keyField;
        this.contextKeyField = contextKeyField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            tracerLib.asyncSpanBeginIn(traceType.render(record), key, record.get(contextKeyField),
                    (SpyContext) record.get(".CTX"));
        }
        return record;
    }
}
