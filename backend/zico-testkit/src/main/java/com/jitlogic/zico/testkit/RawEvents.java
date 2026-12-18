package com.jitlogic.zico.testkit;

import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import java.util.function.ToIntFunction;

/**
 * Escape hatch for trace data the Local Tracer never sends (3-element TRACE_ATTR, EXCEPTION_REF, exception causes,
 * ...). Written into the trc payload after the call's attributes and before its children.
 */
@FunctionalInterface
public interface RawEvents {

    /**
     * @param out    writer of the trc payload
     * @param symbol returns the id of a Symbol, queueing its STRING_DEF in the agd payload if it was not sent yet
     */
    void write(TraceDataWriter out, ToIntFunction<String> symbol);
}
