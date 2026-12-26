package com.jitlogic.zorka.core.spy.output;

import com.jitlogic.zorka.common.cbor.*;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolRegistrySenderVisitor;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.*;
import com.jitlogic.zorka.core.spy.stracer.ChunkedCborInput;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;

import java.util.List;
import java.util.Map;


public class STraceHttpOutput extends ZicoOutput {

    private TraceDataScanner scanner;
    private SymbolRegistrySenderVisitor visitor;
    private CborDataWriter writer;

    public static int chunksLength(STraceBufChunk chunks) {
        int len = 0;
        for (STraceBufChunk c  = chunks; c != null; c = c.getNext()) {
            len = Math.max(len, c.getExtOffset()+c.getPosition());
        }
        return len;
    }


    public STraceHttpOutput(ZorkaConfig config, Map<String,String> conf, SymbolRegistry registry, TraceTransport transport) {
        super(config, conf, registry, transport);
        writer = new CborDataWriter(65536, 65536);
        visitor = new SymbolRegistrySenderVisitor(registry, new TraceDataWriter(writer));
        scanner = new TraceDataScanner(visitor, null);
    }


    private void resetState() {
        if (log.isDebugEnabled()) {
            log.debug("Resetting state ...");
        }
        visitor.reset();
        writer.reset();
        isClean = true;
    }


    @Override
    protected void process(List<SymbolicRecord> obj) {
        for (SymbolicRecord sr : obj) {
            try {
                long rt = retryTime;
                sessionExpired = false;
                for (int i = 0; i < retries+1; i++) {
                    STraceBufChunk chunk = (STraceBufChunk) sr;
                    try {
                        boolean stored = true;
                        synchronized (scanner) {
                            CborInput input = new ChunkedCborInput(chunk);
                            new TraceDataReader(new CborDataReader(input), new TraceDataScanner(visitor, null)).run();
                            if (writer.position() > 0) {
                                stored = send(TraceTransport.AGD, writer.getBuf(), writer.position(), 0L, 0L, isClean)
                                        .result() == TraceTransport.Result.STORED;
                                if (stored) {
                                    writer.reset();
                                    isClean = false;
                                }
                            }
                        }

                        if (stored && send(TraceTransport.TRC, chunk.getBuffer(), chunk.getPosition(),
                                chunk.getTraceId2(), chunk.getTraceId1(), false).result() == TraceTransport.Result.STORED) {
                            break;
                        }
                        resetState();
                    } catch (Exception e) {
                        log.error("Error sending trace record: " + e + ". Resetting connection.", e);
                        resetState();
                    }

                    try {
                        log.debug("Will retry (wait=" + rt + ")");
                        Thread.sleep(rt);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        log.debug("Interrupted while waiting to retry; dropping trace record.");
                        return;
                    }

                    rt *= retryTimeExp;
                }
            } catch (Error e) {
                // The output goes on (see ZorkaAsyncThread), but the Symbols and methods marked as sent may be in the
                // bytes dropped here: start a new session.
                resetState();
                throw e;
            }
        }
    }


}
