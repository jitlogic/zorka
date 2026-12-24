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

package com.jitlogic.zorka.common.tracedata;

import java.io.IOException;
import java.io.Serializable;
import java.util.List;
import java.util.Map;


/**
 * Represents trace information about single method execution.
 * May contain references to information about calls from this method.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class TraceRecord implements SymbolicRecord, Serializable {


    /**
     * Overflow record will be discarded regardless of method execution time and other conditions.
     */
    public static final int OVERFLOW_FLAG = 0x0001;

    /**
     * Indicates that new trace has been started from here.
     */
    public static final int TRACE_BEGIN = 0x0002;

    /**
     * Exception thrown from method called from frame hasn't been handled and has been thrown out of current frame.
     */
    public static final int EXCEPTION_PASS = 0x0004;

    /**
     * Exception thrown from method called current frame has been wrapped and thrown out of current frame.
     */
    public static final int EXCEPTION_WRAP = 0x0008;

    /**
     * Indicates that parent method has been dropped due to short execution time.
     */
    public static final int DROPPED_PARENT = 0x0010;

    /**
     * Forces current method to be added to trace.
     */
    public static final int FORCE_TRACE = 0x0020;

    /** The flags take the low bits of {@link #flagsErrors}, the number of errors the rest. */
    private static final int FLAGS_BITS = 8;

    private static final int FLAGS_MASK = (1 << FLAGS_BITS) - 1;

    /** Highest number of errors a record can hold. */
    public static final int MAX_ERRORS = (1 << (32 - FLAGS_BITS)) - 1;

    /**
     * Symbol ids of the class name, method name and signature, null until set (by {@link #fixup}). May be shared with
     * other records: replaced, never changed.
     */
    private SymbolicMethod method;

    /**
     * Class-method-signature ID (agent internal, transient);
     */
    private int mid;

    /**
     * Various flags (see *_FLAG constants defined above) and the number of (catched) errors, up to {@link #MAX_ERRORS}.
     */
    private int flagsErrors;

    /** Method start time (nanos since JVM start) */
    private long tstart;

    /** Method finish time (nanos since JVM start) */
    private long tstop;

    /**
     * Number of instrumented method calls performed from this method (and recursively from all subsequent calls.
     */
    private long calls;

    /**
     * If not null, this reference contains trace marker (that identifies and delimits traces).
     * Tracer can submit trace when exiting from method marked by trace marker.
     */
    private TraceMarker marker;

    /**
     * Exception caught on method exit (if any)
     */
    private Object exception;

    /**
     * Parent trace record represents information about method execution from which current method execution was called.
     */
    private TraceRecord parent;

    /**
     * Attributes grabbed at this method execution (by spy instrumentation engine) and records of the method executions
     * called directly from this execution; null when there are none.
     */
    private TraceRecordDetails details;


    public TraceRecord() {
    }

    /**
     * Creates trace record.
     *
     * @param parent parent record
     */
    public TraceRecord(TraceRecord parent) {
        setParent(parent);
    }


    /**
     * Creats shallow copy of trace record object.
     *
     * @return copy of trace record
     */
    public TraceRecord copy() {
        TraceRecord tr = new TraceRecord();
        tr.method = method;
        tr.flagsErrors = flagsErrors;
        tr.tstart = tstart;
        tr.tstop = tstop;
        tr.mid = mid;
        tr.calls = calls;
        tr.marker = marker;
        tr.exception = exception;
        tr.parent = parent;
        tr.details = details;
        return tr;
    }


    /**
     * Sets new parent for this method. Current record 'inherits'
     * trace marker of its parent.
     *
     * @param parent parent record
     */
    public void setParent(TraceRecord parent) {
        this.parent = parent;

        if (parent != null) {
            this.marker = parent.getMarker();
        }
    }


    /**
     * Returns custom attribute value.
     *
     * @param attrId ID referring to symbol name from symbol registry
     * @return attribute value or null if no attribute has been found
     */
    public Object getAttr(int attrId) {
        return details != null ? details.attr(attrId) : null;
    }


    /**
     * Returns number of custom attributes attached to this method via Spy.
     *
     * @return number of attributes
     */
    public int numAttrs() {
        return details != null ? details.numAttrs() : 0;
    }


    /**
     * @return live, read-only view of the custom attributes, in the order they were first set, or null when there are none
     */
    public Map<Integer, Object> getAttrs() {
        return numAttrs() > 0 ? details.attrs() : null;
    }


    private TraceRecordDetails details() {
        if (details == null) {
            details = new TraceRecordDetails();
        }
        return details;
    }


    /**
     * Sets custom attribute value.
     *
     * @param attrId  ID referring to symbol name from symbol registry
     * @param attrVal attribute value
     */
    public void setAttr(int attrId, Object attrVal) {
        details().setAttr(attrId, attrVal);
    }


    /**
     * Attaches trace record of method execution called from current execution (i.e.
     * described by this record).
     *
     * @param child child trace record
     */
    public void addChild(TraceRecord child) {
        details().addChild(child);
        child.parent = this;
    }


    /**
     * Returns child record.
     *
     * @param i child record index (starting with 0)
     * @return child trace record.
     */
    public TraceRecord getChild(int i) {
        return i < numChildren() ? details.child(i) : null;
    }


    /**
     * Return number of child trace records stored by current record.
     *
     * @return number of records
     */
    public int numChildren() {
        return details != null ? details.numChildren() : 0;
    }


    /**
     * @return live, read-only view of the child records, or null when there are none
     */
    public List<TraceRecord> getChildren() {
        return numChildren() > 0 ? details.children() : null;
    }


    public TraceRecord getParent() {
        return parent;
    }


    /**
     * Returns number of calls registered by tracer when executing
     * recorded method. This includes method described by this trace
     * record, so it is equal or greater than 1.
     *
     * @return number of calls
     */
    public long getCalls() {
        return calls;
    }


    public void setCalls(long calls) {
        this.calls = calls;
    }


    public void setFlags(int flags) {
        flagsErrors = (flagsErrors & ~FLAGS_MASK) | (flags & FLAGS_MASK);
    }


    /**
     * Returns number of exceptions thrown and registered by tracer
     * when executing method recorded by this trace record.
     *
     * @return number of errors
     */
    public long getErrors() {
        return flagsErrors >>> FLAGS_BITS;
    }


    /** @param errors number of errors; one above {@link #MAX_ERRORS} is kept as that */
    public void setErrors(long errors) {
        flagsErrors = (flagsErrors & FLAGS_MASK) | ((int) Math.min(errors, MAX_ERRORS) << FLAGS_BITS);
    }


    public int getClassId() {
        return method != null ? method.getClassId() : 0;
    }


    public void setClassId(int classId) {
        method = new SymbolicMethod(classId, getMethodId(), getSignatureId());
    }


    public int getMethodId() {
        return method != null ? method.getMethodId() : 0;
    }


    public void setMethodId(int methodId) {
        method = new SymbolicMethod(getClassId(), methodId, getSignatureId());
    }


    public int getSignatureId() {
        return method != null ? method.getSignatureId() : 0;
    }


    public void setSignatureId(int signatureId) {
        method = new SymbolicMethod(getClassId(), getMethodId(), signatureId);
    }


    public long getTstart() {
        return tstart;
    }

    public void setTstart(long tstart) {
        this.tstart = tstart;
    }

    public long getTstop() {
        return tstop;
    }

    public void setTstop(long tstop) {
        this.tstop = tstop;
    }

    public long getDuration() {
        return tstart < tstop ? tstop-tstart : 0;
    }

    public Object getException() {
        return exception;
    }


    public void setException(Object exception) {
        this.exception = exception;
    }


    /**
     * If method recorded by this trace has thrown an exception,
     * looks for exception. Traverses method call tree if needed
     * as exception can be actually thrown by another method and
     * tracer would avoid storing copy of exception in this particular
     * record.
     * <p/>
     * Note that this is mainly used in collector/viewer, not agent.
     * It expects that exceptions will be already converted to symbolic form,
     * so it is useful only after trace has been finished and submitted.
     *
     * @return exception object
     */
    public SymbolicException findException() {

        if (exception instanceof SymbolicException) {
            return (SymbolicException) exception;
        } else if (hasFlag(EXCEPTION_PASS) && numChildren() > 0) {
            return getChild(numChildren() - 1).findException();
        }

        return null;
    }

    /**
     * @return true when an exception left this method, held here or by a child call ({@link #EXCEPTION_PASS}), and the
     * marker does not say it is expected
     */
    public boolean hasUnexpectedException() {
        return (exception != null || hasFlag(EXCEPTION_PASS))
                && (marker == null || !marker.hasFlag(TraceMarker.EXPECTED_ERROR));
    }


    public TraceMarker getMarker() {
        return marker;
    }


    public void setMarker(TraceMarker marker) {
        this.marker = marker;
    }


    /**
     * Returns wall clock time of method execution represented by this record.
     * Note that wall clock time is set only for records with trace markers
     * (that is, beginning of a trace). This is for performance reasons.
     * In practice this means that this value refers to exact time when first
     * method of recorded trace has been called. Zero is returned otherwise.
     *
     * @return wall clock time of method execution
     */
    public long getClock() {
        return marker != null ? marker.getClock() : 0L;
    }


    /**
     * Returns trace ID of method execution represented by this method.
     * Trace ID is set only for records with trace markers attached.
     *
     * @return
     */
    public int getTraceId() {
        return marker != null ? marker.getTraceId() : 0;
    }


    @Override
    public void traverse(MetadataChecker checker) throws IOException {
        method = new SymbolicMethod(checker.checkSymbol(getClassId(), this), checker.checkSymbol(getMethodId(), this),
                checker.checkSymbol(getSignatureId(), this));

        if (exception instanceof SymbolicException) {
            ((SymbolicException) exception).traverse(checker);
        }

        if (numAttrs() > 0) {
            details = details.checked(checker, this);
        }

        for (int i = 0; i < numChildren(); i++) {
            getChild(i).traverse(checker);
        }

        if (marker != null && hasFlag(TRACE_BEGIN)) {
            marker.traverse(checker);
        }
    }


    /**
     * Cleans up record for reuse. This is used to limit amount of
     * memory consumed by subsequent allocations (thus imposing less
     * strain on gabage collection).
     * <p/>
     * Trace records are not actually pooled in any way, but can often
     * be reused while tracing subsequent method calls.
     */
    public void clean() {
        tstart = tstop = 0;
        method = null;
        mid = 0;
        details = null;
        marker = parent != null ? parent.getMarker() : null;
        calls = 0;
        flagsErrors = 0;
        exception = null;
    }


    /**
     * Enabled additional flag bits.
     *
     * @param flag flag bits to enable
     */
    public void markFlag(int flag) {
        flagsErrors |= flag & FLAGS_MASK;
    }


    /**
     * Returns true if any flag bits from argument is enabled in this record.
     *
     * @param flag
     * @return
     */
    public boolean hasFlag(int flag) {
        return 0 != (flagsErrors & flag & FLAGS_MASK);
    }


    public int getFlags() {
        return flagsErrors & FLAGS_MASK;
    }


    /**
     * Returns true if record is part of recorded trace.
     * This method is implemented for readability purposes,
     * so algorithmic code like TraceBuilder will be easier
     * to understand. Do not factor it out.
     *
     * @return true if record is part of recorded trace
     */
    public boolean inTrace() {
        return marker != null;
    }


    /**
     * Returns true if record is empty (no actual frame has been
     * recorded in it). This method is implemented for readability
     * purposes, so algorithmic code like TraceBuilder will be easier
     * to understand. Do not factor it out.
     *
     * @return true if record is empty
     */
    public boolean isEmpty() {
        return mid == 0;
    }


    /**
     * Traverses through call tree and converts all exception objects into symbolic forms.
     * This operation is performed just before submitting tracer to output (file or collector).
     *
     * @param symbols agent's symbol registry
     * @param rule    says whose message is not recorded
     */
    public void fixup(SymbolRegistry symbols, ExceptionMessageRule rule) {

        if (getClassId() == 0 && mid != 0) {
            SymbolicMethod cms = symbols.methodDef(mid);
            if (cms != null) {
                method = cms;
            }
        }

        for (int i = 0; i < numChildren(); i++) {
            getChild(i).fixup(symbols, rule);
        }

        if (exception instanceof Throwable) {
            exception = new SymbolicException((Throwable) exception, symbols, !hasFlag(EXCEPTION_WRAP), rule);
        }
    }


    /**
     * Returns true if method can be dropped if - as interim method - had too
     * short execution time.
     *
     * @return true if this method can be dropped from trace
     */
    public boolean isInterimDroppable() {
        return exception == null
                && numAttrs() == 0
                && !hasFlag(TRACE_BEGIN)
                && numChildren() == 1;
    }

    @Override
    public String toString() {
        return "TraceRecord(classId=" + getClassId() + ", methodId=" + getMethodId() + ", " + marker + ")";
    }

    public int getMid() {
        return mid;
    }

    public void setMid(int mid) {
        this.mid = mid;
    }

    public DTraceContext getDTraceState() {
        return marker != null ? marker.getDstate() : null;
    }
}
