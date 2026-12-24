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

package com.jitlogic.zorka.core.spy.stracer;

import com.jitlogic.zorka.common.cbor.TraceRecordFlags;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.cbor.CBOR;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.jitlogic.zorka.common.cbor.CBOR.*;
import static com.jitlogic.zorka.common.cbor.TraceDataTags.*;

/**
 * Efficient implementation of trace handler that produces CBOR data stream.
 * See ZICO documentation for detailed data format description.
 *
 * This implementation is mostly GC-free and tries to incur minimum performance penalty.
 *
 * @author Rafal Lewczuk
 */
public class STraceHandler extends TraceHandler {

    /** One for all handlers: each thread has a handler, and getting a logger takes a lock of the logger factory. */
    private static final Logger log = LoggerFactory.getLogger(STraceHandler.class);

    public static final int STACK_DEFAULT_SIZE = 384;

    public static final int TICK_SHIFT = 16;
    public static final int BPOS_SHIFT = 32;

    public static final int TRACEID_BITS = 16;
    public static final long TRACEID_MASK = 0x00FFFF0000000000L;

    public static final int  TSTAMP_BITS = 40;
    public static final long TSTAMP_MASK = 0x000000FFFFFFFFFFL;

    public static final int  CALLS_BITS = 32;
    public static final long CALLS_MASK = 0x00000000FFFFFFFFL;

    public static final int  TPOS_BITS  = 32;
    public static final long TPOS_MASK  = 0xFFFFFFFF00000000L;

    public static final long TF_BITS = 56;
    public static final long TF_MASK = 0xff00000000000000L;

    public static final long TF_SUBMIT_TRACE  = ((long)TraceRecordFlags.TF_SUBMIT_TRACE) << TF_BITS;
    public static final long TF_SUBMIT_METHOD = ((long)TraceRecordFlags.TF_SUBMIT_METHOD) << TF_BITS;
    public static final long TF_DROP_TRACE    = ((long)TraceRecordFlags.TF_DROP_TRACE) << TF_BITS;
    public static final long TF_ERROR_MARK    = ((long)TraceRecordFlags.TF_ERROR_MARK) << TF_BITS;

    /** Maximum nesting of lists and maps in an attribute value; a deeper one (or a cycle) is stored as text. */
    private static final int MAX_ATTR_DEPTH = 64;



    private final long minMethodTime;
    private long minTraceTime = 1000000; // Approximately 1s

    /**
     * If true, streaming mode will be enabled. In streaming mode tracer
     * will be able to send partial data. In non-streaming mode data will
     * be sent only at the end of top-level trace.
     */
    private final boolean streamingEnabled;

    protected STraceBufManager bufManager;
    protected STraceBufChunk chunk = null;
    /** Currently selected output buffer. */
    protected byte[] buffer;
    /** Buffer position and buffer length. */
    protected int bufOffs;
    protected int bufPos;
    protected int bufLen;

    protected int lastPos = 0;

    protected int nchunks = 0;

    protected int minChunks = 2, maxChunks = 16;

    /** Trace buffer output */
    protected ZorkaSubmitter<SymbolicRecord> output;

    protected SymbolRegistry symbols;

    private final boolean debugEnabled;
    private final boolean traceEnabled;

    private long traceId1, traceId2;
    private long spanId;

    /**
     * Contains 'image' of traced thread call stack containing basic information needed to manage tracing process.
     *
     * Each stack frame is represented by 3 entries:
     * W0: [tstamp|tid|flags]
     * W1: [calls|bufpos]
     * W2: [mid|---]
     *
     * Where:
     * tstamp [40 bit] - timestamp (ticks, 65536ns each)
     * tid    [16 bit] - trace ID  (only for frames marking trace beginning)
     * flags  [8 bit]  - additional flags: TF_ERROR [1], TF_SUBMIT_TRACE[2], TF_SPLIT [4]
     * calls  [32 bit] - counts (encountered) calls;
     * bufpos [32 bit]  - start position in output buffer (used in retracting unneeded records)
     */
    private long[] stack = new long[STACK_DEFAULT_SIZE];

    private final static int W0_OFF = 3;
    private final static int W1_OFF = 2;
    private final static int W2_OFF = 1;

    /** Position of first unused slot in stack[]. If non-zero, Entry0 is at [stackPos-2], Entry1 is at [stackPos-1]. */
    private int stackPos = 0;

    /** Number of traces marked on stack (increases with each recursive  */
    private int tracePos = 0;

    /** Stack length is kept separately, so we avoid indirection when refering to it. */
    private int stackLen = STACK_DEFAULT_SIZE;

    /** Identity hash code of last seen exception. */
    private int exceptionId;

    /** Used to generate UUIDs of traces. */
    private Random random = new Random();

    public STraceHandler(boolean streamingEnabled, STraceBufManager bufManager,
                         SymbolRegistry symbols, TracerTuner tracerTuner, ZorkaSubmitter<SymbolicRecord> output) {


        this.streamingEnabled = streamingEnabled;
        this.minMethodTime = TraceHandler.minMethodTime;

        this.bufManager = bufManager;
        this.tuner = tracerTuner;
        this.symbols = symbols;
        this.output = output;

        this.debugEnabled = log.isDebugEnabled();
        this.traceEnabled = log.isTraceEnabled();
    }


    public void traceEnter(int methodId, long tstamp) {
        if (disabled) return;

        disabled = true;

        if (stackPos == 1 && 0 == (stack[0] >> TSTAMP_BITS)) {
            bufPos = 0;
        } else if (stackLen - stackPos < 3) {
            extendStack();
        }

        if (bufLen - bufPos < 16) {
            nextChunk();
        }

        lastPos = bufPos;
        buffer[bufPos++] = (byte)0xc3;   // TAG_TRACE_START
        buffer[bufPos++] = (byte)0x82;   // ARR_BASE+3
        writeUInt(UINT_BASE, methodId);  // TODO rozwinąć ręcznie
        writeULong(UINT_BASE, tstamp);   // TODO rozwinąć ręcznie

        stack[stackPos] = tstamp;
        stack[stackPos+1] = 1 + ((long)(bufPos + bufOffs) << 32);
        stack[stackPos+2] = methodId;

        stackPos += 3;

        disabled = false;
    }

    private final static int MID_MASK = 0x00ffffff;

    public void traceReturn(long tstamp) {
        if (disabled) return;
        if (stackPos == 0) return;

        disabled = true;

        long w2 = stack[stackPos-W2_OFF];
        long w1 = stack[stackPos-W1_OFF];
        long w0 = stack[stackPos-W0_OFF];

        long dur = tstamp - (w0 & TSTAMP_MASK);
        int tid = (int)((w0 & TRACEID_MASK) >> TSTAMP_BITS);
        int pos = (int)(w1 >> TPOS_BITS);
        long calls = w1 & CALLS_MASK;

        boolean fsm = 0 != (w0 & TF_SUBMIT_METHOD);

        if (tuningEnabled) {
            // The tuner needs the call time in nanoseconds, which dur is not once nanoTime passes 40 bits, and dur
            // also decides which records are written, so it stays as it is. Masking the difference gives the right
            // call time for any start timestamp.
            tuningProbe((int)(w2 & MID_MASK), tstamp, (tstamp - w0) & TSTAMP_MASK);
        }

        if (dur >= minMethodTime || fsm || pos < bufOffs || tid != 0) {
            // Output trace flags (if any)
            int flags = (int)(w1 >>> TF_BITS);
            writeUInt(TAG_BASE, TAG_TRACE_END);
            writeUInt(ARR_BASE, flags != 0 ? 3 : 2);
            writeULong(UINT_BASE, tstamp);
            writeULong(UINT_BASE, calls);
            if (flags != 0) writeUInt(UINT_BASE, flags);
            write(BREAK_CODE);
        } else {
            bufPos = pos - bufOffs;
        }

        stackPos -= 3;

        if (tid != 0) {

            tracePos--;

            boolean forceSubmit = 0 != (w0 & TF_SUBMIT_TRACE);

            if (traceEnabled) {
                log.trace("TraceReturn: streamingEnabled=" + streamingEnabled + ", tracePos=" + tracePos
                        + ", stackPos=" + stackPos + ", dur=" + dur + ", minTraceTime=" + minTraceTime
                        + ", submitTrace=" + forceSubmit);
            }

            if ((streamingEnabled || tracePos == 0) && (dur >= minTraceTime || forceSubmit)) {
                flush();
            }

            // Reset UUID
            if (tracePos == 0) {
                traceId1 = traceId2 = 0;
            }
        }

        if (stackPos > 0) {
            long spp = stack[stackPos-W1_OFF];
            stack[stackPos-W1_OFF] =  ((spp & CALLS_MASK) + calls) | (spp & TPOS_MASK);
            if (fsm) {
                stack[stackPos-W0_OFF] |= TF_SUBMIT_METHOD;
            }
        } else  {
            if (bufOffs == 0) {
                bufPos = 0;
            } else {
                dropTrace();
            }
        }

        disabled = false;
    }


    public void serializeException(Throwable e) {
        if (bufLen - bufPos < 3) nextChunk();

        int id = System.identityHashCode(e);

        if (id == exceptionId) {
            // Known (already written) exception - save reference to it;
            writeUInt(CBOR.TAG_BASE, TAG_EXCEPTION_REF);
            writeUInt(UINT_BASE, id);
        } else {
            // Unknown exception
            writeUInt(TAG_BASE, TAG_EXCEPTION);
            writeUInt(ARR_BASE, 5);
            writeInt(id);
            writeInt(symbols.symbolId(e.getClass().getName()));
            String message = getExceptionMessageRule().hides(e) ? null : ThrowableUtil.message(e);
            writeString(message != null ? message : "");
            writeInt(0); // TODO generate proper causeId

            // Stack trace
            StackTraceElement[] stk = ThrowableUtil.stackTrace(e);
            writeUInt(CBOR.ARR_BASE, stk.length);
            for (StackTraceElement el : stk) {
                writeUInt(CBOR.ARR_BASE, 4);
                writeInt(symbols.symbolId(el.getClassName()));
                writeInt(symbols.symbolId(el.getMethodName()));
                writeInt(symbols.symbolId(el.getFileName()));
                writeInt(el.getLineNumber() >= 0 ? el.getLineNumber() : 0);
            }
        }
    }


    public void traceError(Object e, long tstamp) {
        if (disabled) return;
        if (stackPos == 0) return;

        serializeException((Throwable)e);
        exceptionId = System.identityHashCode(e);

        int mid = (int)(stack[stackPos-W2_OFF] & MID_MASK);

        stack[stackPos-W0_OFF] |= (TF_SUBMIT_METHOD|TF_ERROR_MARK);

        traceReturn(tstamp);

        if (tuningEnabled) {
            tunStats.markRank(mid, ERROR_PENALTY);
        }
    }

    @Override
    public DTraceContext getDTraceState() {
        // TODO to be implemented
        return null;
    }

    @Override
    public DTraceContext parentDTraceState() {
        // TODO to be implemented
        return null;
    }

    @Override
    public void setDTraceState(DTraceContext state) {
        // TODO to be implemented
    }

    @Override
    public void traceBegin(int traceId, long clock, int flags) {
        if (stackPos == 0) return;

        long w0 = stack[stackPos-W0_OFF];
        stack[stackPos-W0_OFF] = (w0 & TSTAMP_MASK) | ((long)traceId << TSTAMP_BITS);

        if (tracePos == 0) {
            traceId1 = random.nextLong();
            traceId2 = random.nextLong();
            spanId = random.nextLong();
            if (chunk != null) {
                chunk.setTraceId1(traceId1);
                chunk.setTraceId2(traceId2);
                chunk.setSpanId(spanId);
                chunk.setStartOffset(lastPos);
            }
        }

        writeUInt(CBOR.TAG_BASE, TAG_TRACE_BEGIN);
        writeUInt(CBOR.ARR_BASE, 3);
        writeLong(clock);
        writeInt(traceId);
        writeLong(spanId);  // TODO ensure that spanId sign does not break things ...
        // TODO parentId

        tracePos++;
    }

    @Override
    public boolean traceBeginIfNone(int traceId, long clock, int flags) {
        if (stackPos == 0 || (stack[stackPos-W0_OFF] & TRACEID_MASK) != 0) {
            return false;
        }
        traceBegin(traceId, clock, flags);
        return true;
    }

    @Override
    public void newAttr(int traceId, int attrId, Object attrVal) {
        if (stackPos == 0) return;

        // Convert before writing anything: a failure must not leave a header without a value.
        attrVal = truncAttr(writableAttr(attrVal));
        if (traceId >= 0) {
            writeUInt(TAG_BASE, TAG_TRACE_ATTR);
            writeUInt(ARR_BASE, 3);
            writeInt(traceId);
        } else {
            writeUInt(CBOR.TAG_BASE, TAG_TRACE_ATTR);
            writeUInt(ARR_BASE, 2);
        }
        stack[stackPos-W0_OFF] |= TF_SUBMIT_METHOD; // TODO submit force behavior is controlled by API, make this thing configurable as in LTracer
        writeUInt(UINT_BASE,attrId);
        writeObject(attrVal);
    }

    /**
     * Returns an equivalent of an attribute value that {@link #writeObject} can write without calling application code:
     * supported scalars as they are, lists and maps as copies, anything else as text. If a list or a map cannot be
     * copied, the whole value becomes text. Never throws.
     */
    private static Object writableAttr(Object value) {
        try {
            return writableCopy(value, 0);
        } catch (Throwable e) {
            return "" + ZorkaUtil.castString(value);
        }
    }

    /** Does the conversion of {@link #writableAttr}; may throw on a broken or too deeply nested list or map. */
    private static Object writableCopy(Object value, int depth) {
        if (value == null || value instanceof String || value instanceof Boolean
                || value == CBOR.BREAK || value == CBOR.UNKNOWN) {
            return value;
        }

        Class<?> c = value.getClass();
        if (c == Byte.class || c == Short.class || c == Integer.class || c == Long.class
                || c == Float.class || c == Double.class) {
            return value;
        }

        if (!(value instanceof List || value instanceof Map)) {
            return "" + ZorkaUtil.castString(value);
        }

        if (depth >= MAX_ATTR_DEPTH) {
            throw new IllegalStateException("Attribute value nested too deeply");
        }

        if (value instanceof List) {
            List<Object> list = new ArrayList<Object>();
            for (Object item : (List<?>) value) {
                list.add(writableCopy(item, depth + 1));
            }
            return list;
        }

        Map<Object, Object> map = new LinkedHashMap<Object, Object>();
        for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
            map.put(writableCopy(e.getKey(), depth + 1), writableCopy(e.getValue(), depth + 1));
        }
        return map;
    }

    @Override
    public void setMinimumTraceTime(long minTraceTime) {
        this.minTraceTime = minTraceTime / 65536;
    }


    private long flags2bits(int flags) {
        long lfbits = 0L;

        if (0 != (flags & TracerLib.SUBMIT_TRACE)) {
            lfbits |= TF_SUBMIT_TRACE;
        } else if (0 != (flags & TracerLib.DROP_TRACE)) {
            lfbits |= TF_DROP_TRACE;
        } else if (0 != (flags & TracerLib.ERROR_MARK)) {
            lfbits |= TF_ERROR_MARK;
        }
        return lfbits;
    }


    @Override
    public void markTraceFlags(int traceId, int flags) {

        long lfbits = flags2bits(flags);

        if (lfbits != 0) {
            for (int i = stackPos - W0_OFF; i >= 0; i -= 3) {
                if ((int) ((stack[i] & TRACEID_MASK) >> TSTAMP_BITS) == traceId) {
                    stack[i] |= lfbits;
                    break;
                }
            }
        }
    }


    @Override
    public void markRecordFlags(int flags) {

        long lfbits = flags2bits(flags);

        if (lfbits != 0 && stackPos >= 3) {
            stack[stackPos-W0_OFF] |= lfbits;
        }
    }


    public boolean isInAnyTrace() {
        for (int i = stackPos - W0_OFF; i >= 0; i -= 3) {
            if ((stack[i] & TRACEID_MASK) != 0) {
                return true;
            }
        }
        return false;
    }


    public boolean isInTrace(int traceId) {
        for (int i = stackPos - W0_OFF; i >= 0; i -= 3) {
            if ((int) ((stack[i] & TRACEID_MASK) >> TSTAMP_BITS) == traceId) {
                return true;
            }
        }
        return false;
    }



    private void extendStack() {
        stack = ZorkaUtil.clipArray(stack, stack.length + 384);
        stackLen = stack.length;
    }


    /** Returns current nano time. */
    protected long ticks() {
        return System.nanoTime() >> TICK_SHIFT;
    }

    /** Returns current wallclock time. */
    protected long clock() { return System.currentTimeMillis(); }




    protected void dropTrace() {
        if (chunk != null) {
            if (chunk.getNext() != null) {
                bufManager.put(chunk.getNext());
                chunk.setNext(null);
            }
            buffer = chunk.getBuffer();
            bufPos = 0;
            bufOffs = 0;
            bufLen = buffer.length;
            nchunks = 1;
        } else {
            buffer = null;
            bufPos = 0;
            bufOffs = 0;
            bufLen = 0;
            nchunks = 0;
        }
    }


    public void flush() {

        if (traceEnabled) {
            log.trace("Flushing: bufLen=" + bufLen + ", bufPos=" + bufPos + ", bufOffs=" + bufOffs);
        }

        if (buffer != null) {
            flushChunk();
        }
        output.submit(chunk);
        chunk = null;

        bufOffs = 0;
    }


    protected void flushChunk() {
        if (buffer != null) {
            chunk.setPosition(bufPos);
            buffer = null;
            bufLen = 0;
            bufOffs += bufPos;
            bufPos = 0;
        }
    }


    protected void nextChunk() {
        if (buffer != null) {
            flushChunk();
        }
        STraceBufChunk ch = bufManager.get();
        ch.setStartOffset(0);
        ch.setExtOffset(bufOffs);
        ch.setNext(chunk);
        ch.setTraceId1(traceId1);
        ch.setTraceId2(traceId2);

        chunk = ch;
        buffer = ch.getBuffer();
        bufLen = buffer.length;
    }


    public void write(int b) {
        if (bufLen - bufPos < 1) nextChunk();
        buffer[bufPos++] = (byte)b;
    }

    public void write(byte[] b) {
        write(b, 0, b.length);
    }

    public void write(byte b[], int off, int len) {
        int bfree = bufLen - bufPos;

        if (bfree == 0) nextChunk();

        int sz = bfree < len ? bfree : len;

        System.arraycopy(b, off, buffer, bufPos, sz);
        bufPos += sz;

        if (sz < len) {
            write(b, off+sz, len-sz);
        }
    }


    public void writeUInt(int base, int i) {
        if (i < CBOR.UINT_CODE1) {
            if (bufLen - bufPos < 1) nextChunk();
            buffer[bufPos++] = (byte)(base+i);
        } else if (i < 0x100) {
            if (bufLen - bufPos < 2) nextChunk();
            buffer[bufPos]   = (byte) (base+CBOR.UINT_CODE1);
            buffer[bufPos+1] = (byte) (i & 0xff);
            bufPos += 2;
        } else if (i < 0x10000) {
            if (bufLen - bufPos < 3) nextChunk();
            buffer[bufPos]   = (byte) (base+CBOR.UINT_CODE2);
            buffer[bufPos+1] = (byte) ((i >> 8) & 0xff);
            buffer[bufPos+2] = (byte) (i & 0xff);
            bufPos += 3;
        } else {
            if (bufLen - bufPos < 5) nextChunk();
            buffer[bufPos]   = (byte) (base+CBOR.UINT_CODE4);
            buffer[bufPos+1] = (byte) ((i >> 24) & 0xff);
            buffer[bufPos+2] = (byte) ((i >> 16) & 0xff);
            buffer[bufPos+3] = (byte) ((i >> 8) & 0xff);
            buffer[bufPos+4] = (byte) (i & 0xff);
            bufPos += 5;
        }
    }

    public void writeULong(int base, long l) {
        if (l <= Integer.MAX_VALUE) {
            writeUInt(base, (int)l);
        } else {
            if (bufLen - bufPos < 9) nextChunk();
            buffer[bufPos] = (byte) (base+CBOR.UINT_CODE8);
            buffer[bufPos+1] = (byte) ((l >> 56) & 0xff);
            buffer[bufPos+2] = (byte) ((l >> 48) & 0xff);
            buffer[bufPos+3] = (byte) ((l >> 40) & 0xff);
            buffer[bufPos+4] = (byte) ((l >> 32) & 0xff);
            buffer[bufPos+5] = (byte) ((l >> 24) & 0xff);
            buffer[bufPos+6] = (byte) ((l >> 16) & 0xff);
            buffer[bufPos+7] = (byte) ((l >> 8) & 0xff);
            buffer[bufPos+8] = (byte)  (l & 0xff);
            bufPos += 9;
        }
    }

    public void writeString(String s)  {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        writeUInt(0x60, b.length);
        write(b);
    }

    public void writeList(List lst) {
        // TODO obsłużyć również array of objects, array of integers itd.
        writeUInt(0x80, lst.size());
        for (Object itm : lst) {
            writeObject(itm);
        }
    }

    public void writeMap(Map<Object,Object> map) {
        writeUInt(0xa0, map.size());
        for (Map.Entry e : map.entrySet()) {
            writeObject(e.getKey());
            writeObject(e.getValue());
        }
    }

    public void writeInt(int i) {
        if (i >= 0) {
            writeUInt(0, i);
        } else {
            writeUInt(0x20, Math.abs(i)-1);
        }
    }

    public void writeLong(long l) {
        if (l >= 0) {
            writeULong(0, l);
        } else {
            writeULong(0x20, Math.abs(l)-1L);
        }
    }

    public void writeFloat(float f) {
        int i = Float.floatToIntBits(f);
        if (bufLen - bufPos < 5) nextChunk();
        buffer[bufPos] = (byte)CBOR.FLOAT_BASE4;
        buffer[bufPos+1] = (byte)((i >> 24) & 0xff);
        buffer[bufPos+2] = (byte)((i >> 16) & 0xff);
        buffer[bufPos+3] = (byte)((i >> 8) & 0xff);
        buffer[bufPos+4] = (byte)(i & 0xff);
        bufPos += 5;
    }

    public void writeDouble(double d) {
        if (bufLen - bufPos < 9) nextChunk();
        long l = Double.doubleToLongBits(d);
        buffer[bufPos] = (byte)CBOR.FLOAT_BASE8;
        buffer[bufPos + 1] = (byte)((l >> 56) & 0xff);
        buffer[bufPos + 2] = (byte)((l >> 48) & 0xff);
        buffer[bufPos + 3] = (byte)((l >> 40) & 0xff);
        buffer[bufPos + 4] = (byte)((l >> 32) & 0xff);
        buffer[bufPos + 5] = (byte)((l >> 24) & 0xff);
        buffer[bufPos + 6] = (byte)((l >> 16) & 0xff);
        buffer[bufPos + 7] = (byte)((l >> 8) & 0xff);
        buffer[bufPos + 8] = (byte)(l & 0xff);
        bufPos += 9;
    }

    public void writeObject(Object obj) {

        if (obj == null) {
            write(CBOR.NULL_CODE);
            return;
        }

        Class<?> c = obj.getClass();
        if (c == Byte.class || c == Short.class || c == Integer.class) {
            writeInt(((Number)obj).intValue());
        } else if (c == Long.class) {
            writeLong(((Number)obj).longValue());
        } else if (c == String.class) {
            writeString((String)obj);
        } else if (obj instanceof List) {
            writeList((List)obj);
        } else if (obj instanceof Map) {
            writeMap((Map)obj);
        } else if (Boolean.FALSE.equals(obj)) {
            write(CBOR.FALSE_CODE);
        } else if (Boolean.TRUE.equals(obj)) {
            write(CBOR.TRUE_CODE);
        } else if (obj == CBOR.BREAK) {
            write(CBOR.BREAK_CODE);
        } else if (c == Float.class) {
            writeFloat((Float)obj);
        } else if (c == Double.class) {
            writeDouble((Double)obj);
        } else if (obj == CBOR.UNKNOWN) {
            write(CBOR.UNKNOWN_CODE);
        } else {
            writeString("" + ZorkaUtil.castString(obj));
        }
    }
}
