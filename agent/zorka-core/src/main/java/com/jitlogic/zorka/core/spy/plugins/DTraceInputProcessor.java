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

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;
import java.util.Random;

import static com.jitlogic.zorka.core.spy.TracerLib.*;

/**
 *
 */
public class DTraceInputProcessor implements SpyProcessor {

    private Tracer tracer;
    private TracerLib tracerLib;

    private Random rand;

    /** Default flags */
    private int defFlags;

    private int addFlags;

    public DTraceInputProcessor(Tracer tracer, TracerLib tracerLib, int defFlags, int addFlags) {
        this.tracer = tracer;
        this.tracerLib = tracerLib;
        this.defFlags = defFlags;
        this.addFlags = addFlags;
        this.rand = new Random();
    }

    private DTraceContext newCtx() {
        return new DTraceContext(rand.nextLong(), rand.nextLong(), 0, rand.nextLong(),
                System.currentTimeMillis(), defFlags);
    }


    @Override
    public Map<String, Object> process(Map<String, Object> rec) {

        DTraceContext ds = (DTraceContext) rec.get(DTRACE);
        if (ds == null) ds = tracer.getHandler().parentDTraceState();

        if (ds != null) {
            ds = new DTraceContext(ds);
            ds.setTstart(System.currentTimeMillis());
        } else {
            ds = TraceContextHeaders.parseInbound(name -> {
                Object v = rec.get(name);
                return v != null ? v.toString() : null;
            }, rec);
        }

        if (ds == null) {
            ds = newCtx();
        } else {
            ds.setParentId(ds.getSpanId());
            ds.setSpanId(rand.nextLong());
        }

        // TODO tutaj ew. decyzja samplera
        int flags = ds.getFlags();
        if (0 != (addFlags & DFK_MASK)) flags &= ~DFK_MASK;
        ds.setFlags(flags | addFlags);

        tracer.getHandler().setDTraceState(ds);
        rec.put(DTRACE, ds);

        String kind = SPAN_KINDS.get(addFlags & DFK_MASK);
        if (kind != null) tracerLib.newAttrById(tracerLib.spanKindAttr, kind);

        // TODO tutaj submit danych do odpowiednich backendów, np. zipkin, jaeger itd. (do zico idzie normalnym tracerem)

        return rec;
    }

}
