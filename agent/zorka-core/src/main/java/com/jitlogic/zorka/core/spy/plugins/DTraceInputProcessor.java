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

    /** Parses standard zipkin context (bunch of headers). */
    public static DTraceContext parseZipkinCtx(Map<String,Object> rec) {
        return TraceContextHeaders.parseZipkin((String) rec.get(DH_B3_TRACEID), (String) rec.get(DH_B3_SPANID),
                (String) rec.get(DH_B3_PARENTID), (String) rec.get(DH_B3_SAMPLED), (String) rec.get(DH_B3_FLAGS));
    }

    private DTraceContext parseJaegerCtx(Map<String,Object> rec) {
        DTraceContext ds = TraceContextHeaders.parseJaeger((String) rec.get(DH_UBER_TID));
        if (ds != null) {
            for (Map.Entry<String,Object> e : rec.entrySet()) {
                String k = e.getKey();
                if (k.startsWith(DH_UBER_CTX) && e.getValue() != null) {
                    ds.getBaggage().put(k.substring(DH_UBER_CTX.length()), e.getValue().toString());
                }
            }
        }
        return ds;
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
        } else if (rec.containsKey(DH_B3_TRACEID)) {
            ds = parseZipkinCtx(rec);
        } else if (rec.containsKey(DH_B3)) {
            ds = TraceContextHeaders.parseZipkinB3((String) rec.get(DH_B3));
        } else if (rec.containsKey(DH_UBER_TID)) {
            ds = parseJaegerCtx(rec);
        } else if (rec.containsKey(DH_W3_TRACEPARENT)) {
            ds = TraceContextHeaders.parseW3((String) rec.get(DH_W3_TRACEPARENT), (String) rec.get(DH_W3_TRACESTATE));
        }

        if (ds == null) {
            ds = newCtx();
        } else {
            ds.setParentId(ds.getSpanId());
            ds.setSpanId(rand.nextLong());
        }

        // TODO tutaj ew. decyzja samplera
        ds.setFlags(ds.getFlags()|addFlags);

        tracer.getHandler().setDTraceState(ds);
        rec.put(DTRACE, ds);

        String kind = SPAN_KINDS.get(addFlags & DFK_MASK);
        if (kind != null) tracerLib.newAttr("span.kind", kind);

        // TODO tutaj submit danych do odpowiednich backendów, np. zipkin, jaeger itd. (do zico idzie normalnym tracerem)

        return rec;
    }

}
