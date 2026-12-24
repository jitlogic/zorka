package com.jitlogic.zico.collector.ingest;

import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.ErrorRule;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.Symbols;
import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.collector.AgentDataHandler;
import com.jitlogic.zorka.common.collector.SymbolDataExtractor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Cuts the Spans out of trc bodies of one Agent Session. Kept per Session so open Method Calls could survive
 * across POSTs later (Streaming Tracer); for now all state is cleared after each POST.
 *
 * <p>{@code recs}/{@code errors} come from two POST-wide counters snapshotted when a Method Call starts and
 * diffed at its TRACE_END, so each event costs O(1) whatever the nesting.
 *
 * <p>A nested Span is in the chunk of every Span around it that the Local Tracer sent. It is taken from the innermost
 * such chunk only: a nested Span with {@code SENT_MARK} is left out here together with all Spans inside it. Each POST
 * is judged by itself, so the order of the chunks does not matter. When the agent knows that the chunk of the nested
 * Span was lost, it writes no {@code SENT_MARK} for that Span in the chunks around it, so the Span is stored from there
 * (when it does: class comment of the agent's {@code LTraceHttpOutput}). With the mark, a lost Span and the Spans inside
 * it show only in the Call Trees of the Spans around it.
 */
final class SpanIndexer implements TraceDataProcessor {

    /** An open Method Call. */
    private static final class Frame {
        final int startPos;
        final long tstart;
        final int methodId;
        final long startedBefore;
        final long withExceptionBefore;
        final int exceptionsBefore;
        final int spansOutBefore;
        boolean holdsException;
        ExceptionInfo ownException;
        OpenSpan span;

        Frame(int startPos, long tstart, int methodId, long startedBefore, long withExceptionBefore,
              int exceptionsBefore, int spansOutBefore) {
            this.startPos = startPos;
            this.tstart = tstart;
            this.methodId = methodId;
            this.startedBefore = startedBefore;
            this.withExceptionBefore = withExceptionBefore;
            this.exceptionsBefore = exceptionsBefore;
            this.spansOutBefore = spansOutBefore;
        }
    }

    /** A Span whose root Method Call is still open. */
    private static final class OpenSpan {
        final long tstamp;
        final int ttypeId;
        final long spanId;
        final long parentId;
        final Map<String, String> attrs = new LinkedHashMap<>();

        OpenSpan(long tstamp, int ttypeId, long spanId, long parentId) {
            this.tstamp = tstamp;
            this.ttypeId = ttypeId;
            this.spanId = spanId;
            this.parentId = parentId;
        }
    }

    private final SymbolRegistry registry;
    private final AgentDataHandler symbolDefs;

    // State of the POST being indexed.
    private String traceId;
    private byte[] body;
    private final ArrayDeque<Frame> calls = new ArrayDeque<>();
    private final ArrayDeque<OpenSpan> spans = new ArrayDeque<>();
    private long started;
    private long withException;
    /** Every EXCEPTION/EXCEPTION_REF of the POST that resolved to an exception, in wire order. */
    private final List<ExceptionInfo> exceptionSeq = new ArrayList<>();
    private final Map<Long, ExceptionInfo> exceptionsById = new HashMap<>();
    private final List<Span> out = new ArrayList<>();

    SpanIndexer(SymbolRegistry registry) {
        this.registry = registry;
        this.symbolDefs = new AgentDataHandler(registry);
    }

    List<Span> index(String traceId, byte[] body) {
        reset();
        this.traceId = traceId;
        this.body = body;
        try {
            new TraceDataReader(new CborDataReader(body), this).run();
            if (!calls.isEmpty()) {
                throw new MalformedTraceException(calls.size() + " Method Call(s) without TRACE_END");
            }
            return List.copyOf(out);
        } finally {
            reset();
        }
    }

    private void reset() {
        traceId = null;
        body = null;
        calls.clear();
        spans.clear();
        started = 0;
        withException = 0;
        exceptionSeq.clear();
        exceptionsById.clear();
        out.clear();
    }

    @Override
    public void stringRef(int symbolId, String symbol) {
        symbolDefs.stringRef(symbolId, symbol);
    }

    @Override
    public void methodRef(int symbolId, int classId, int methodId, int signatureId) {
        symbolDefs.methodRef(symbolId, classId, methodId, signatureId);
    }

    @Override
    public void traceStart(int pos, long tstart, int methodId) {
        calls.push(new Frame(pos, tstart, methodId, started, withException, exceptionSeq.size(),
                out.size()));
        started++;
    }

    @Override
    public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {
        Frame top = current("TRACE_BEGIN");
        if (top.span != null) {
            return; // a second TRACE_BEGIN in the same Method Call
        }
        long parent = parentId == 0 && !spans.isEmpty() ? spans.peek().spanId : parentId;
        top.span = new OpenSpan(tstamp, ttypeId, spanId, parent);
        spans.push(top.span);
    }

    @Override
    public void traceAttr(int attrId, Object attrVal) {
        current("TRACE_ATTR");
        if (!spans.isEmpty()) {
            putAttr(spans.peek(), attrId, attrVal);
        }
    }

    @Override
    public void traceAttr(int ttypeId, int attrId, Object attrVal) {
        current("TRACE_ATTR");
        if (spans.isEmpty()) {
            return; // no Span to own it
        }
        OpenSpan target = spans.peek();
        if (ttypeId != 0) {
            for (Iterator<OpenSpan> it = spans.iterator(); it.hasNext(); ) {
                OpenSpan s = it.next();
                if (s.ttypeId == ttypeId) {
                    target = s;
                    break;
                }
            }
        }
        putAttr(target, attrId, attrVal);
    }

    private void putAttr(OpenSpan span, int attrId, Object attrVal) {
        span.attrs.putIfAbsent(Symbols.name(registry, attrId), String.valueOf(attrVal));
    }

    @Override
    public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                          Map<Integer, Object> attrs) {
        Frame top = current("EXCEPTION");
        ExceptionInfo info = Symbols.exception(registry, classId, message, stackTrace,
                cause != 0 ? exceptionsById.get(cause) : null);
        exceptionsById.put(excId, info);
        holdException(top, info);
    }

    @Override
    public void exceptionRef(long excId) {
        holdException(current("EXCEPTION_REF"), exceptionsById.get(excId));
    }

    private void holdException(Frame frame, ExceptionInfo info) {
        if (!frame.holdsException) {
            frame.holdsException = true;
            withException++;
        }
        if (info != null) {
            if (frame.ownException == null) {
                frame.ownException = info;
            }
            exceptionSeq.add(info);
        }
    }

    @Override
    public void traceEnd(int pos, long tstop, long callCount, int flags) {
        if (calls.isEmpty()) {
            throw new MalformedTraceException("TRACE_END without TRACE_START at byte " + pos);
        }
        Frame f = calls.pop();
        if (f.span == null) {
            return;
        }
        OpenSpan s = spans.pop();
        boolean nested = !spans.isEmpty();
        if (nested && (flags & ErrorRule.SENT_MARK) != 0) {
            // Sent on its own, in a chunk that also holds the shorter Spans found inside it here.
            out.subList(f.spansOutBefore, out.size()).clear();
            return;
        }

        ExceptionInfo exception = f.ownException;
        if (exception == null && exceptionSeq.size() > f.exceptionsBefore) {
            exception = exceptionSeq.get(f.exceptionsBefore);
        }
        String klass;
        String method;
        SymbolicMethod m = registry.methodDef(f.methodId);
        if (m != null) {
            klass = Symbols.name(registry, m.getClassId());
            method = Symbols.name(registry, m.getMethodId());
        } else {
            klass = "<unknown>";
            method = "<unknown:" + f.methodId + ">";
        }
        byte[] bytes = Arrays.copyOfRange(body, f.startPos, pos);
        CborPayload payload = new CborPayload(gzip(bytes), SymbolDataExtractor.extractSymbolData(registry, bytes));

        out.add(new Span(traceId, s.spanId, s.parentId, Symbols.name(registry, s.ttypeId), s.tstamp,
                tstop - f.tstart, callCount, (int) (started - f.startedBefore),
                (int) (withException - f.withExceptionBefore), ErrorRule.inError(flags, f.holdsException, true),
                klass, method, s.attrs, exception, payload));
    }

    private Frame current(String what) {
        Frame top = calls.peek();
        if (top == null) {
            throw new MalformedTraceException(what + " outside any Method Call");
        }
        return top;
    }

    private static byte[] gzip(byte[] data) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length / 2 + 32);
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bos.toByteArray();
    }
}
