/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;

public class DTraceOutputProcessor implements SpyProcessor {

    private Tracer tracer;
    private TracerLib tracerLib;

    private int delFlags;
    private int addFlags;

    public DTraceOutputProcessor(Tracer tracer, TracerLib tracerLib, int delFlags, int addFlags) {
        this.tracer = tracer;
        this.tracerLib = tracerLib;
        this.delFlags = delFlags;
        this.addFlags = addFlags;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> rec) {

        DTraceContext ds =  (DTraceContext) rec.get(DTRACE);
        if (ds == null) ds = tracer.getHandler().parentDTraceState();

        if (ds != null) {
            ds = TraceContextHeaders.childContext(ds, delFlags, addFlags);

            tracer.getHandler().setDTraceState(ds);
            rec.put(DTRACE, ds);

            String kind = SPAN_KINDS.get(addFlags & DFK_MASK);
            if (kind != null) tracerLib.newAttrById(tracerLib.spanKindAttr, kind);

            // a dropped context writes no headers
            if (TraceContextHeaders.hasTraceId(ds)) TraceContextHeaders.format(ds, rec);
        }

        return rec;
    }
}
