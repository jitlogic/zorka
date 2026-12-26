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

package com.jitlogic.zorka.core.spy.output;

import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.common.util.*;

import java.util.*;

/**
 * Tracer output sending data to remote ZICO collector using ZICO2+CBOR protocol.
 * <p/>
 * A nested Span sent on its own is also in the chunk of every Span around it, there with {@code SENT_MARK}, so that zico
 * stores it once. When its own chunk is lost (the queue was full, or the last retry failed), it goes without the mark
 * and zico stores it from the chunk around it. The mark stays, and zico shows the Span only in the Call Trees of the
 * Spans around it, when
 * <ul>
 * <li>an attempt to send its chunk ended without a clear answer (the chunk is not known to be stored, and
 * {@link TraceTransport.Answer#surelyNotStored()} is false): zico may have stored it, and would not recognise it in
 * another chunk, so it is not risked to store it twice;</li>
 * <li>zico took the chunk but dropped it (malformed or too large);</li>
 * <li>the output was replaced (agent reload) while the chunk was in its queue or being sent, and the new output sent the
 * Span around it first.</li>
 * </ul>
 * Within one output the Span around a lost one is never ahead of it: it ends, and so is queued, later, and one thread
 * sends the queue in order. Outputs to different zicos do not disturb each other: each marks and reads what it lost
 * itself ({@link #setOutput}). The old and the new output of a reload send to the same zico and share one mark.
 * <p/>
 * One order across an agent reload can still store the Span around twice: the new output sends it with the mark on the
 * nested Span, zico stores it but the reply is lost; then the old output gives up on the nested Span's chunk; the new
 * output's retry goes without the mark, so it holds more Spans and zico does not recognise it as the same chunk.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class LTraceOutput extends ZicoOutput {

    private static final int C_SHIFT = 0;
    private static final int M_SHIFT = 21;
    private static final int S_SHIFT = 42;

    private static final int K_MASK = 0x001fffff;

    private int lastMid = 0, nExceptions;
    private Map<Long,Integer> mids = new HashMap<Long, Integer>();

    private BitVector symbolsSent = new BitVector();

    private int TBUFSZ = 512 * 1024, ABUFSZ = 128 * 1024;

    private CborDataWriter adw = new CborDataWriter(ABUFSZ, ABUFSZ, false), tdw = new CborDataWriter(TBUFSZ, TBUFSZ, false);
    private TraceDataWriter atdw = new TraceDataWriter(adw), ttdw = new TraceDataWriter(tdw);

    /** Whose "unsent" mark this output sets and reads. */
    private int output = TraceMarker.EXTERNAL;

    /** See {@link #setSharedIds}. */
    private boolean sharedIds;

    public LTraceOutput(ZorkaConfig config, Map<String,String> conf, SymbolRegistry registry, TraceTransport transport) {
        super(config, conf, registry, transport);
    }

    /**
     * Called before {@code start()}.
     *
     * @param output {@link TraceMarker#EXTERNAL} (the default) or {@link TraceMarker#EMBEDDED}: the zico this output
     *               sends to, for its "unsent" marks
     */
    public void setOutput(int output) {
        this.output = output;
    }

    /**
     * Called before {@code start()}. With two outputs to zico both are told to share.
     *
     * @param sharedIds true: a Span without a distributed context gets the ids that its marker keeps for all outputs
     *                  ({@link TraceMarker#ids}), the same in each attempt; false (the default): this output draws
     *                  new ones in each attempt and stores nothing
     */
    public void setSharedIds(boolean sharedIds) {
        this.sharedIds = sharedIds;
    }

    private static long cms2key(int classId, int methodId, int signatureId) {
        return ((long)classId) | (((long)methodId) << M_SHIFT) | (((long)signatureId) << S_SHIFT);
    }

    private static int key2cms(long cms, int shift) {
        return (int)((cms >>> shift) & K_MASK);
    }

    private int ref(int id) {

        if (!symbolsSent.get(id)) {
            String s = registry.symbolName(id);
            if (s != null) {
                atdw.stringRef(id, s);
            }
            symbolsSent.set(id);
        }

        return id;
    }

    private int mid(TraceRecord tr) {
        int classId = ref(tr.getClassId());
        int methodId = ref(tr.getMethodId());
        int signatureId = ref(tr.getSignatureId());

        long key = cms2key(classId, methodId, signatureId);

        Integer mid = mids.get(key);

        if (mid == null) {
            lastMid++;
            mid = lastMid;
            mids.put(key, mid);
            atdw.methodRef(mid, classId, methodId, signatureId);
        }

        return mid;
    }

    private void processTraceRecord(TraceRecord tr) {
        ttdw.traceStart(tdw.position(), tr.getTstart(), mid(tr));

        TraceMarker tm = tr.getMarker();
        if (tr.hasFlag(TraceRecord.TRACE_BEGIN)) {
            DTraceContext ds = tm.getDstate();
            ttdw.traceBegin(tm.getClock(), ref(tm.getTraceId()),
                ds != null ? ds.getSpanId() : sharedIds ? tm.ids(rand).spanId : rand.nextLong(),
                ds != null ? ds.getParentId() : 0L);
        }

        Map<Integer,Object> attrs = tr.getAttrs();

        // Attributes (if any)
        if (attrs != null) {
            for (Map.Entry<Integer,Object> e : attrs.entrySet()) {
                ttdw.traceAttr(ref(e.getKey()), ZorkaUtil.castString(e.getValue()));
            }
        }

        long dt = 0;

        List<TraceRecord> ctrs = tr.getChildren();

        // Child trace records (if any)
        if (ctrs != null) {
            for (TraceRecord ctr : ctrs) {
                processTraceRecord(ctr);
            }
        }

        if (tr.getException() != null) {
            SymbolicException se = (SymbolicException)(tr.getException());

            List<int[]> stack = new ArrayList<int[]>(se.getStackTrace().length);

            for (SymbolicStackElement ste : se.getStackTrace()) {
                stack.add(new int[] { ref(ste.getClassId()), ref(ste.getMethodId()), ref(ste.getFileId()), ste.getLineNum() });
            }

            // TODO generate proper causeID and proper binding between nException and causeId
            ttdw.exception(++nExceptions, ref(se.getClassId()), ""+se.getMessage(), 0, stack, null);
        }

        ttdw.traceEnd(0, tr.getTstop(), tr.getCalls(), wireFlags(tr));
    } // processTraceRecord()


    /** Flags of a Span's marker that say something about the Span itself, not about each of its Method Calls. */
    private static final int SPAN_MARKS = TraceMarker.ERROR_MARK | TraceMarker.SENT_MARK | TraceMarker.EXPECTED_ERROR;

    /**
     * The TRACE_END flags of a record: the flags of its marker without {@code DROP_INTERIM} (it only steers the tracer
     * and is the Streaming Tracer's error bit on the wire), with the Span's marks only on the record that begins the
     * Span. That record gets {@code ERROR_MARK} here too, as a Span too short to be sent on its own has none from
     * {@code TraceGroupRules.submit}, and loses {@code SENT_MARK} when this output lost the Span's own chunk. The
     * marker's flags are not changed: other outputs and a resend read them again.
     */
    private int wireFlags(TraceRecord tr) {
        TraceMarker tm = tr.getMarker();
        if (tm == null) {
            return 0;
        }
        int flags = tm.getFlags() & ~TraceMarker.DROP_INTERIM;
        if (!tr.hasFlag(TraceRecord.TRACE_BEGIN)) {
            return flags & ~SPAN_MARKS;
        }
        if (tm.isUnsent(output)) {
            flags &= ~TraceMarker.SENT_MARK;
        }
        return tr.hasUnexpectedException() ? flags | TraceMarker.ERROR_MARK : flags;
    }


    private void resetState() {
        symbolsSent.reset();
        mids.clear();
        lastMid = 0;
        isClean = true;
    }


    /** Runs on the application's thread. */
    @Override
    public boolean submit(SymbolicRecord record) {
        boolean taken = super.submit(record);
        // without a queue process() has run here and decided itself
        if (!taken && qlen > 0) {
            markUnsent(record);
        }
        return taken;
    }


    private void markUnsent(SymbolicRecord record) {
        if (record instanceof TraceRecord) {
            TraceMarker tm = ((TraceRecord) record).getMarker();
            if (tm != null) {
                tm.markUnsent(output);
            }
        }
    }


    @Override
    protected void process(List<SymbolicRecord> obj) {
        for (SymbolicRecord sr : obj) {
            try {
                if (!sendRecord(sr)) {
                    markUnsent(sr);
                }
            } catch (Error e) {
                // The output goes on (see ZorkaAsyncThread), but the Symbols and methods marked as sent may be in the
                // bytes dropped here: start a new session. The record may be stored, so it is not marked as unsent.
                resetState();
                throw e;
            }
        }
    }


    /**
     * Sends one record, with retries.
     *
     * @return false when it was given up and no attempt can have stored it in zico
     */
    private boolean sendRecord(SymbolicRecord sr) {
        boolean maybeStored = false;
        long rt = retryTime;
        sessionExpired = false;
        for (int i = 0; i < retries+1; i++) {
            try {
                adw.reset();
                tdw.reset();
                nExceptions = 0;

                if (sr instanceof TraceRecord) {
                    TraceRecord tr = (TraceRecord) sr;
                    processTraceRecord(tr);
                }

                boolean stored = true;

                if (adw.position() > 0) {
                    byte[] data = ZorkaUtil.clipArray(adw.getBuf(), adw.position()); // TODO get rid of this allocation
                    stored = send(TraceTransport.AGD, data, data.length, 0, 0, isClean).result()
                            == TraceTransport.Result.STORED;
                    if (stored) {
                        isClean = false;
                    }
                }

                if (stored && tdw.position() > 0) {
                    long traceId1 = 0, traceId2 = 0;
                    if (sr instanceof TraceRecord) {
                        TraceMarker tm = ((TraceRecord)sr).getMarker();
                        if (tm.getDstate() != null) {
                            traceId1 = tm.getDstate().getTraceId1();
                            traceId2 = tm.getDstate().getTraceId2();
                        } else if (sharedIds) {
                            TraceMarker.Ids ids = tm.ids(rand);
                            traceId1 = ids.traceId1;
                            traceId2 = ids.traceId2;
                        } else {
                            traceId1 = rand.nextLong();
                            traceId2 = rand.nextLong();
                        }
                    }
                    byte[] data = ZorkaUtil.clipArray(tdw.getBuf(), tdw.position()); // TODO get rid of this allocation
                    TraceTransport.Answer answer =
                            send(TraceTransport.TRC, data, data.length, traceId1, traceId2, false);
                    stored = answer.result() == TraceTransport.Result.STORED;
                    maybeStored |= !stored && !answer.surelyNotStored();
                }

                if (stored) {
                    return true;
                }
                resetState();

            } catch (Exception e) {
                // a failure of the encoding, so nothing of the trace was sent; the transport logs its own failures
                log.error("Error sending trace record: " + e + ". Resetting connection.", e);
                resetState();
            }

            try {
                log.debug("Will retry (wait=" + rt + ")");
                Thread.sleep(rt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.debug("Interrupted while waiting to retry; dropping trace record.");
                return maybeStored;
            }

            rt *= retryTimeExp;
        } // for
        return maybeStored;
    }
}
