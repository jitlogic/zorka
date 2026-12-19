package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;

import java.util.LinkedHashMap;
import java.util.Map;

/** The headers a carrier must hold after {@code injectContext}: the codec's output for the context in the record. */
public final class ContextHeaders {

    private ContextHeaders() {
    }

    /** Names to values, as the codec writes them for the child context in {@code rec.get("DTRACE")}. */
    public static Map<String, String> expected(Map<String, Object> rec) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        TraceContextHeaders.format((DTraceContext) rec.get("DTRACE"), out);
        Map<String, String> res = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> e : out.entrySet()) {
            if (e.getValue() != null) {
                res.put(e.getKey(), e.getValue().toString());
            }
        }
        return res;
    }
}
