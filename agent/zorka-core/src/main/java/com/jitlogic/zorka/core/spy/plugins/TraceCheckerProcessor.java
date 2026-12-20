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
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;

import java.util.Map;

public class TraceCheckerProcessor implements SpyProcessor {

    private final int traceId;

    private final boolean any;

    private final Tracer tracer;

    /** Passes the record on inside a trace of the given Trace Type only. */
    public TraceCheckerProcessor(Tracer tracer, int traceId) {
        this.tracer = tracer;
        this.traceId = traceId;
        this.any = false;
    }

    /** Passes the record on inside a trace of any Trace Type. */
    public TraceCheckerProcessor(Tracer tracer) {
        this.tracer = tracer;
        this.traceId = 0;
        this.any = true;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        TraceHandler handler = tracer.getHandler();
        return (any ? handler.isInAnyTrace() : handler.isInTrace(traceId)) ? record : null;
    }
}
