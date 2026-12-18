package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.ErrorRule;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Symbols;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the Call Tree of one Span's trace data. Keeps an explicit stack of open Method Calls, so deep trees cannot
 * overflow the Java stack. Mirrors {@code SpanIndexer} (same error rule, same exception holding), but never throws
 * for unbalanced data: stray events are ignored and unclosed Method Calls are closed with duration 0.
 */
final class CallTreeBuilder implements TraceDataProcessor {

    /** An open Method Call. */
    private static final class Frame {
        final int methodId;
        final long tstart;
        final long offsetNs;
        boolean beginsSpan;
        int ttypeId;
        boolean holdsException;
        ExceptionInfo exception;
        final Map<String, String> attrs = new LinkedHashMap<>();
        final List<MethodCall> children = new ArrayList<>();

        Frame(int methodId, long tstart, long offsetNs) {
            this.methodId = methodId;
            this.tstart = tstart;
            this.offsetNs = offsetNs;
        }
    }

    private final SymbolRegistry registry;
    private final ArrayDeque<Frame> stack = new ArrayDeque<>();
    private final Map<Long, ExceptionInfo> exceptionsById = new HashMap<>();
    private MethodCall root;
    private long rootStart;

    CallTreeBuilder(SymbolRegistry registry) {
        this.registry = registry;
    }

    /**
     * Closes Method Calls left open and returns the root.
     *
     * @throws IllegalStateException if the data held no Method Call
     */
    MethodCall root() {
        while (!stack.isEmpty()) {
            Frame f = stack.peek();
            end(f.tstart, 0);
        }
        if (root == null) {
            throw new IllegalStateException("no Method Call");
        }
        return root;
    }

    @Override
    public void stringRef(int symbolId, String symbol) {
        registry.putSymbol(symbolId, symbol);
    }

    @Override
    public void methodRef(int symbolId, int classId, int methodId, int signatureId) {
        registry.putMethod(symbolId, classId, methodId, signatureId);
    }

    @Override
    public void traceStart(int pos, long tstart, int methodId) {
        if (stack.isEmpty() && root == null) {
            rootStart = tstart;
        }
        stack.push(new Frame(methodId, tstart, tstart - rootStart));
    }

    @Override
    public void traceEnd(int pos, long tstop, long calls, int flags) {
        if (stack.isEmpty()) {
            return; // stray TRACE_END
        }
        end(tstop, flags);
    }

    private void end(long tstop, int flags) {
        Frame f = stack.pop();
        MethodCall call = new MethodCall(name(f.methodId), tstop - f.tstart, f.offsetNs,
                ErrorRule.inError(flags, f.holdsException, f.beginsSpan), f.attrs, f.exception, f.children);
        Frame parent = stack.peek();
        if (parent != null) {
            parent.children.add(call);
        } else if (root == null) {
            root = call;
        } // else: a later top-level Method Call, a stored payload holds exactly one
    }

    @Override
    public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {
        Frame top = stack.peek();
        if (top == null || top.beginsSpan) {
            return;
        }
        top.beginsSpan = true;
        top.ttypeId = ttypeId;
    }

    @Override
    public void traceAttr(int attrId, Object attrVal) {
        Frame top = stack.peek();
        if (top != null) {
            putAttr(top, attrId, attrVal);
        }
    }

    @Override
    public void traceAttr(int ttypeId, int attrId, Object attrVal) {
        Frame top = stack.peek();
        if (top == null) {
            return;
        }
        Frame target = top;
        // The stack iterates from the innermost Method Call outwards.
        for (Frame f : stack) {
            if (f.beginsSpan && (ttypeId == 0 || f.ttypeId == ttypeId)) {
                target = f;
                break;
            }
        }
        putAttr(target, attrId, attrVal);
    }

    private void putAttr(Frame f, int attrId, Object attrVal) {
        f.attrs.putIfAbsent(Symbols.name(registry, attrId), String.valueOf(attrVal));
    }

    @Override
    public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                          Map<Integer, Object> attrs) {
        Frame top = stack.peek();
        if (top == null) {
            return;
        }
        ExceptionInfo info = Symbols.exception(registry, classId, message, stackTrace,
                cause != 0 ? exceptionsById.get(cause) : null);
        exceptionsById.put(excId, info);
        hold(top, info);
    }

    @Override
    public void exceptionRef(long excId) {
        Frame top = stack.peek();
        if (top != null) {
            hold(top, exceptionsById.get(excId));
        }
    }

    private static void hold(Frame f, ExceptionInfo info) {
        f.holdsException = true;
        if (f.exception == null) {
            f.exception = info;
        }
    }

    private String name(int methodId) {
        SymbolicMethod m = registry.methodDef(methodId);
        if (m == null) {
            return "<unknown>.<unknown:" + methodId + ">()";
        }
        return Symbols.name(registry, m.getClassId()) + "." + Symbols.name(registry, m.getMethodId()) + "()";
    }
}
