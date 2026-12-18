package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.collector.SymbolDataRetriever;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ZorkaUtil;

/** The Call Tree of a stored Span. Stateless; the CBOR is decoded on every call. */
public final class CallTrees {

    private CallTrees() {
    }

    /**
     * @throws IllegalArgumentException if the Span has no payload or one of an unknown type
     * @throws IllegalStateException    if the stored data is corrupt ({@code "corrupt payload: ..."})
     */
    public static MethodCall of(Span span) {
        if (span.payload() == null) {
            throw new IllegalArgumentException("span " + Span.hex(span.spanId()) + " has no payload");
        }
        if (span.payload() instanceof DecodedPayload d) {
            return d.root();
        }
        if (span.payload() instanceof CborPayload p) {
            return decode(p);
        }
        throw new IllegalArgumentException("unsupported payload type " + span.payload().getClass().getName());
    }

    private static MethodCall decode(CborPayload p) {
        try {
            SymbolRegistry registry = SymbolDataRetriever.retrieve(p.symbolData());
            CallTreeBuilder builder = new CallTreeBuilder(registry);
            new TraceDataReader(new CborDataReader(ZorkaUtil.gunzip(p.traceData())), builder).run();
            return builder.root();
        } catch (RuntimeException e) {
            throw new IllegalStateException("corrupt payload: " + e.getMessage(), e);
        }
    }
}
