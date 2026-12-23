package com.jitlogic.zorka.core.spy.output;

import com.jitlogic.zorka.common.tracedata.TraceRecord;

import java.util.List;

public interface DTraceFormatter {

    /**
     * Formats records from the head of {@code acc} into one message of at most {@code hardLimit} bytes. Removes from
     * {@code acc} the records it returns and those it drops; the rest stays for the next call.
     *
     * @return the message, or {@code null} when nothing is left to send ({@code acc} is then empty)
     */
    byte[] format(List<TraceRecord> acc, int softLimit, int hardLimit);


}
