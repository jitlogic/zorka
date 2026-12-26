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

package com.jitlogic.zorka.core.spy.ltracer;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceGroup;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfigProps;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;

import java.util.ArrayList;
import java.util.List;

/**
 * Groups all tracer engine components and global settings.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class LTracer extends Tracer {

    /**
     * Thread local serving trace builder objects for application threads
     */
    private ThreadLocal<LTraceHandler> localHandlers =
            new ThreadLocal<LTraceHandler>() {
                public LTraceHandler initialValue() {
                    return new LTraceHandler(LTracer.this, symbolRegistry, tracerTuner);
                }
            };


    /** Open Async Spans of this tracer. */
    private volatile AsyncTable asyncTable;

    /** False when the agent runs with {@code tracer = no}: Async Spans do nothing then. */
    private volatile boolean asyncEnabled = true;


    /** Settings of the queue lengths as messages show them when nobody gave names: {HTTP output, Zabbix output}. */
    static final String[] QUEUE_KEYS = {"tracer.net.http.qlen", "tracer.net.qlen"};

    /** The same as the user wrote them; replaced as a whole, never changed. */
    private volatile String[] queueNames = QUEUE_KEYS;


    /** Ids of the attributes the tracer itself sets. */
    private final int componentAttr, spanKindAttr, threadIdAttr, linksAttr, linksDroppedAttr;


    /** Creates a tracer with the default Async Span bounds. */
    public LTracer(ZtxMatcherSet matcherSet, SymbolRegistry symbolRegistry, TracerTuner tuner) {
        this(matcherSet, symbolRegistry, tuner, new AsyncTable(AgentConfigProps.TRACER_ASYNC_MAX_DEFV,
                AgentConfigProps.TRACER_ASYNC_TIMEOUT_DEFV * 1000000L, System::nanoTime));
    }


    public LTracer(ZtxMatcherSet matcherSet, SymbolRegistry symbolRegistry, TracerTuner tuner, AsyncTable asyncTable) {
        super(matcherSet, symbolRegistry, tuner);
        this.asyncTable = asyncTable;
        this.componentAttr = attrId(symbolRegistry, "component");
        this.spanKindAttr = attrId(symbolRegistry, "span.kind");
        this.threadIdAttr = attrId(symbolRegistry, "thread.id");
        this.linksAttr = attrId(symbolRegistry, "zorka.links");
        this.linksDroppedAttr = attrId(symbolRegistry, "zorka.links.dropped");
    }


    /** A tracer that only carries outputs (tests) has no registry. */
    private static int attrId(SymbolRegistry symbolRegistry, String name) {
        return symbolRegistry != null ? symbolRegistry.symbolId(name) : 0;
    }


    public AsyncTable getAsyncTable() {
        return asyncTable;
    }


    /** Replaces the table of open Async Spans (the open ones are forgotten); for tests that need their own clock. */
    public void setAsyncTable(AsyncTable asyncTable) {
        this.asyncTable = asyncTable;
    }


    public boolean isAsyncEnabled() {
        return asyncEnabled;
    }


    public void setAsyncEnabled(boolean asyncEnabled) {
        this.asyncEnabled = asyncEnabled;
    }


    /** Sets the names of {@code tracer.net.http.qlen} and {@code tracer.net.qlen} to show in messages. */
    public void setQueueNames(String http, String zabbix) {
        this.queueNames = new String[] { http, zabbix };
    }


    /** @return the names of the queue length settings: {HTTP output, Zabbix output} */
    String[] getQueueNames() {
        return queueNames;
    }


    /**
     * Begins an Async Span keyed by an object, as a child of the innermost Span of the calling thread (or as a
     * Root Span when there is none). Does nothing for a null key or when the key already has an open Async Span.
     *
     * @param traceType Trace Type of the Span
     * @param key       key object (compared by identity, held weakly)
     * @param mid       method id shown as the method of the Span
     */
    public void asyncBegin(String traceType, Object key, int mid) {
        begin(traceType, key, mid, null, false, null, null, 0);
    }


    /**
     * Begins an Async Span keyed by an object, as a child of the context bound to {@code contextKey} (a hand-off or an
     * open Async Span) and a member of its trace group, whatever Span the calling thread is in. Like
     * {@link #asyncBegin} when the context key is null or has no live entry.
     */
    public void asyncBeginIn(String traceType, Object key, int mid, Object contextKey) {
        begin(traceType, key, mid, contextKey, false, null, null, 0);
    }


    /**
     * Begins an Async Span of an inbound call ({@code span.kind=server}). In no Span it is a Root Span that continues
     * the trace context of the carrier (or a new trace when the carrier has none); in a Span it is a child of that
     * Span and the carrier's context becomes a link. A carrier that throws counts as one without a context.
     */
    public void asyncBeginFrom(String traceType, Object key, int mid, Object carrier, CarrierAccess access) {
        asyncBeginFrom(traceType, key, mid, carrier, access, TracerLib.DFK_SERVER);
    }


    /**
     * Like {@link #asyncBeginFrom(String, Object, int, Object, CarrierAccess)} with the span kind of the Async Span
     * given: it goes into {@code span.kind} and into the flags of the Span's context (where the Zipkin output reads
     * it). A value that is not a {@code DFK_*} kind gives a Span without a kind.
     *
     * @param spanKind {@code DFK_*} kind, e.g. {@link TracerLib#DFK_CONSUMER} for a received message
     */
    public void asyncBeginFrom(String traceType, Object key, int mid, Object carrier, CarrierAccess access,
                               int spanKind) {
        begin(traceType, key, mid, null, true, carrier, access, spanKind & TracerLib.DFK_MASK);
    }


    private void begin(String traceType, Object key, int mid, Object contextKey, boolean inbound, Object carrier,
                       CarrierAccess access, int kind) {
        AsyncTable table = asyncTable;
        if (key == null || !asyncEnabled || table.get(key) != null) {
            return;
        }

        DTraceContext parent = null;
        TraceGroup group = null;
        AsyncTable.Entry in = contextKey != null ? table.get(contextKey) : null;
        if (in instanceof AsyncSpan) {
            parent = ((AsyncSpan) in).getContext();
            group = ((AsyncSpan) in).getGroup();
        } else if (in instanceof HandOff) {
            parent = ((HandOff) in).getContext();
            group = ((HandOff) in).getGroup();
        }
        boolean root = false;
        if (parent == null) {
            LTraceHandler handler = getLtHandler();
            parent = handler.currentSpanContext();
            root = parent == null || parent.getSpanId() == 0;
            group = root ? new TraceGroup() : handler.currentGroup();
        }

        DTraceContext ctx;
        String link = null;
        if (!root) {
            ctx = LTraceHandler.spanContext(parent);
            if (inbound) {
                link = carrierLink(carrier, access);
            }
        } else {
            ctx = LTraceHandler.spanContext(inbound ? remoteContext(carrier, access) : null);
        }
        ctx.setFlags((ctx.getFlags() & ~TracerLib.DFK_MASK) | kind);

        TraceMarker marker = new TraceMarker(symbolRegistry.symbolId(traceType), System.currentTimeMillis());
        marker.setMinimumTime(TraceMarker.getMinTraceTime());
        marker.setDstate(ctx);
        marker.setGroup(group, root);

        TraceRecord record = new TraceRecord();
        record.setMid(mid);
        record.setTstart(table.now());
        record.setCalls(1);
        record.markFlag(TraceRecord.TRACE_BEGIN);
        record.setMarker(marker);
        record.setAttr(componentAttr, TraceHandler.truncAttr(traceType));
        String kindName = inbound ? TracerLib.SPAN_KINDS.get(kind) : null;
        if (kindName != null) {
            record.setAttr(spanKindAttr, kindName);
        }
        if (link != null) {
            LTraceHandler.addLink(record, linksAttr(), linksDroppedAttr(), link);
        }

        if (table.putIfAbsent(key, new AsyncSpan(record, group, root)) == AsyncTable.Put.ADDED) {
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_BEGUN);
        }
    }


    /** @return the remote context of an inbound carrier (with span id), or null when none parses or it throws */
    private static DTraceContext remoteContext(final Object carrier, final CarrierAccess access) {
        if (carrier == null || access == null) {
            return null;
        }
        try {
            DTraceContext r = TraceContextHeaders.parseInbound(name -> access.get(carrier, name), null);
            return r != null && (r.getTraceId1() != 0 || r.getTraceId2() != 0) && r.getSpanId() != 0 ? r : null;
        } catch (Throwable e) {
            return null;
        }
    }


    /** @return the carrier's context as a link, or null when it has none, it does not parse, or it throws */
    private static String carrierLink(Object carrier, CarrierAccess access) {
        if (carrier == null || access == null) {
            return null;
        }
        try {
            String link = TraceContextHeaders.existingLink(access, carrier);
            return link != TraceContextHeaders.NO_CONTEXT && !link.isEmpty() ? link : null;
        } catch (Throwable e) {
            return null;
        }
    }


    int linksAttr() {
        return linksAttr;
    }


    int linksDroppedAttr() {
        return linksDroppedAttr;
    }


    /**
     * Writes the key's open Async Span's own context into an outbound carrier (never replacing a header; an existing
     * context becomes a link of the Async Span; a failing carrier is skipped) and sets its {@code span.kind}.
     *
     * @param spanKind     {@code DFK_*} kind of the call
     * @param fallbackMode propagation mode ({@code DFM_*}) used when the Span's context has none
     */
    public void asyncInject(Object key, int spanKind, final Object carrier, CarrierAccess access, int fallbackMode) {
        if (key == null || !asyncEnabled) {
            return;
        }
        AsyncTable.Entry e = asyncTable.get(key);
        if (!(e instanceof AsyncSpan)) {
            return;
        }
        AsyncSpan span = (AsyncSpan) e;
        String kind = TracerLib.SPAN_KINDS.get(spanKind & TracerLib.DFK_MASK);
        if (kind != null) {
            span.setAttr(spanKindAttr, kind);
        }
        if (carrier == null || access == null) {
            return;
        }
        final DTraceContext ctx = span.getContext();
        int m = ctx.getFlags() & TracerLib.DFM_MASK;
        final int mode = m != 0 ? m : fallbackMode;
        try {
            String link = TraceContextHeaders.inject(access, carrier, h -> TraceContextHeaders.formatOwn(ctx, mode, h));
            if (link != null) {
                span.addLink(linksAttr(), linksDroppedAttr(), link);
            }
        } catch (Throwable t) {
            // a carrier of the application must never break it
        }
    }


    /** Sets an attribute of the key's open Async Span, from any thread; a null value sets nothing. */
    public void asyncAttr(Object key, int attrId, Object value) {
        if (key == null || value == null || !asyncEnabled) {
            return;
        }
        AsyncTable.Entry e = asyncTable.get(key);
        if (e instanceof AsyncSpan) {
            ((AsyncSpan) e).setAttr(attrId, TraceHandler.truncAttr(value));
        }
    }


    /** Lengthens the age limit of the key's open Async Span ({@link AsyncTable#extend}), from any thread. */
    public void asyncTimeout(Object key, long nanos) {
        if (key == null || !asyncEnabled) {
            return;
        }
        AsyncTable table = asyncTable;
        if (table.get(key) instanceof AsyncSpan) {
            table.extend(key, nanos);
        }
    }


    /** @return the attribute of the key's open Async Span, or null when there is none */
    public Object asyncGet(Object key, int attrId) {
        if (key == null || !asyncEnabled) {
            return null;
        }
        AsyncTable.Entry e = asyncTable.get(key);
        return e instanceof AsyncSpan ? ((AsyncSpan) e).getAttr(attrId) : null;
    }


    /**
     * Ends the key's Async Span on the calling thread and emits it by the rules of its trace group.
     *
     * @param error null or {@code Boolean.FALSE}: no error; a Throwable: error and recorded exception; other: error
     * @return the duration of the ended Span (ns), or -1 when this call ended no open Async Span
     */
    public long asyncEnd(Object key, Object error) {
        AsyncTable table = asyncTable;
        if (key == null || !asyncEnabled || !(table.get(key) instanceof AsyncSpan)) {
            return -1;
        }
        AsyncTable.Entry e = table.remove(key);
        if (!(e instanceof AsyncSpan)) {
            return -1;
        }
        AsyncSpan span = (AsyncSpan) e;
        long tstop = table.now();
        switch (span.end(tstop, error)) {
            case AsyncSpan.END_NOW:
                AgentDiagnostics.inc(AgentDiagnostics.ASYNC_ENDED);
                try {
                    return TraceGroupRules.asyncEnded(this, symbolRegistry, span, tstop, error).getDuration();
                } catch (Throwable t) {
                    // an exception of the application that cannot be recorded (its getMessage throws): the Span is
                    // lost, the caller (a processor) must not throw
                    return tstop - span.getTstart();
                }
            case AsyncSpan.END_DEFERRED:
                // a detached Span whose thread has not left its frame yet: the thread emits it then
                AgentDiagnostics.inc(AgentDiagnostics.ASYNC_ENDED);
                return tstop - span.getTstart();
            case AsyncSpan.END_ABANDONED:
                // a detach its thread abandoned: never emitted, counted as it would be at its expiry
                AgentDiagnostics.inc(AgentDiagnostics.ASYNC_EXPIRED);
                return -1;
            default:
                return -1;
        }
    }


    /**
     * On the return or error path of a method whose frame began a Span: makes that Span the open Async Span of the
     * key once the frame returns, instead of submitting or dropping it. The key is claimed now, so an end that comes
     * before the return is kept and emitted at the return. Does nothing for a null key, when the innermost frame
     * began no Span (or is not the method {@code mid}), or when the key has an entry already.
     *
     * @param mid method id the innermost frame must have (the Probe's method), 0 for any (direct form)
     */
    public void detach(Object key, int mid) {
        if (key == null || !asyncEnabled) {
            return;
        }
        LTraceHandler handler = getLtHandler();
        TraceRecord top = handler.realTop();
        if (top == null || !top.hasFlag(TraceRecord.TRACE_BEGIN) || top.getMarker() == null
                || (mid != 0 && top.getMid() != mid) || handler.isDetaching()) {
            return;
        }
        AsyncTable table = asyncTable;
        if (table.get(key) != null) {
            return;
        }

        handler.currentSpanContext(); // ids now, so that resume on the key can name this Span as parent
        TraceMarker marker = top.getMarker();
        TraceGroup group = marker.getGroup();
        boolean owner = marker.isGroupOwner();
        boolean joins = group == null;
        if (joins) {
            boolean outermost = true;
            for (TraceRecord tr = top.getParent(); tr != null; tr = tr.getParent()) {
                if (tr.hasFlag(TraceRecord.TRACE_BEGIN)) {
                    outermost = false;
                    break;
                }
            }
            group = outermost ? new TraceGroup() : handler.currentGroup();
            owner = outermost;
        }

        AsyncSpan span = new AsyncSpan(top, group, owner, true);
        if (table.putIfAbsent(key, span) == AsyncTable.Put.ADDED) {
            // only now: a Span that is not detached (full table, key taken meanwhile) must pop as it would have
            if (joins) {
                marker.setGroup(group, owner);
                span.setJoinedGroup();
            }
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_BEGUN);
            handler.setDetaching(span);
        }
    }


    /**
     * Moves the open Async Span or hand-off of the old key to the new key, keeping its timing, attributes and
     * context. Does nothing when the old key has none, the new key has one, or either is null.
     */
    public void rekey(Object oldKey, Object newKey) {
        if (oldKey == null || newKey == null || !asyncEnabled) {
            return;
        }
        asyncTable.rekey(oldKey, newKey);
    }


    /**
     * Binds the key to the context of the calling thread's current Span (a hand-off). Does nothing for a null key,
     * without a current Span, or when the Span's context has no span id. A dropped context from {@code dtraceInput}
     * (inbound {@code b3: 0}) has a span id: it is handed off, so the resumed Span stays dropped instead of starting
     * a sampled trace. A key that holds an Async Span keeps it; one that holds an earlier hand-off is rebound to the
     * newer context.
     */
    public void handOff(Object key) {
        if (key == null || !asyncEnabled) {
            return;
        }
        LTraceHandler handler = getLtHandler();
        DTraceContext ctx = handler.currentSpanContext();
        if (ctx == null || ctx.getSpanId() == 0) {
            return;
        }

        AsyncTable table = asyncTable;
        HandOff entry = new HandOff(ctx, handler.currentGroup());
        for (;;) {
            AsyncTable.Put put = table.putIfAbsent(key, entry);
            if (put == AsyncTable.Put.OVERFLOW) {
                return; // counted by the table
            }
            if (put == AsyncTable.Put.EXISTS) {
                AsyncTable.Entry old = table.get(key);
                if (old != null && !(old instanceof HandOff)) {
                    return; // the key keeps its Async Span
                }
                if (old == null || !table.replace(key, old, entry)) {
                    continue; // a one-shot resume took the old hand-off (or another thread rebound it) meanwhile
                }
            }
            AgentDiagnostics.inc(AgentDiagnostics.HAND_OFFS);
            return;
        }
    }


    /**
     * At entry of the receiving method: begins a child Span of the key's hand-off (or Async Span) on the current
     * frame; it ends when the method returns. Does nothing for a null key or when the thread is already in a trace.
     *
     * @param traceType Trace Type of the child Span
     */
    public void resume(Object key, String traceType) {
        resume(key, traceType, null, false);
    }


    /**
     * Like {@link #resume(Object, String)}, with two options for a key that holds a hand-off (an Async Span is
     * neither timed nor removed).
     *
     * @param waitAttr attribute for the whole milliseconds since the latest hand-off of the key, null for none
     * @param once     removes the hand-off, so that no other resume finds it
     * @return true when this call began a Span
     */
    public boolean resume(Object key, String traceType, String waitAttr, boolean once) {
        if (key == null || !asyncEnabled) {
            return false;
        }
        LTraceHandler handler = getLtHandler();
        if (handler.realTop().inTrace()) {
            return false; // the work is in a Call Tree already
        }

        DTraceContext parent;
        TraceGroup group;
        Long wait = null;
        AsyncTable table = asyncTable;
        AsyncTable.Entry e = table.get(key);
        while (once && e instanceof HandOff && !table.remove(key, e)) {
            e = table.get(key); // resumed by another thread, or rebound meanwhile
        }
        if (e instanceof AsyncSpan) {
            parent = ((AsyncSpan) e).getContext();
            group = ((AsyncSpan) e).getGroup();
        } else if (e instanceof HandOff) {
            parent = ((HandOff) e).getContext();
            group = ((HandOff) e).getGroup();
            wait = waitAttr != null ? (table.now() - e.getCreated()) / 1000000 : null;
        } else {
            AgentDiagnostics.inc(AgentDiagnostics.RESUME_MISSES);
            return false;
        }

        handler.resumeSpan(symbolRegistry.symbolId(traceType), LTraceHandler.spanContext(parent), group);
        handler.newAttr(-1, componentAttr, traceType);
        handler.newAttr(-1, threadIdAttr, "" + Thread.currentThread().getId());
        if (wait != null) {
            handler.newAttr(-1, symbolRegistry.symbolId(waitAttr), wait);
        }
        AgentDiagnostics.inc(AgentDiagnostics.RESUMES);
        return true;
    }


    /**
     * Returns trace even handler receiving events from local application thread.
     *
     * @return trace event handler (trace builder object)
     */
    public TraceHandler getHandler() {
        return localHandlers.get();
    }

    public LTraceHandler getLtHandler() {
        return localHandlers.get();
    }


    @Override
    public boolean submit(SymbolicRecord record) {
        List<ZorkaSubmitter<SymbolicRecord>> all = outputs.get();
        if (all.isEmpty()) {
            return true; // no output configured: nothing was rejected
        }
        // every output gets the record; one that rejected it (a full queue) makes the record dropped, even when the
        // others (metric pushes accept anything) took it
        boolean submitted = true;
        for (ZorkaSubmitter<SymbolicRecord> output : all) {
            submitted &= output.submit(record);
        }
        return submitted;
    }

    @Override
    public synchronized void shutdown() {
        List<ZorkaSubmitter<SymbolicRecord>> old = outputs.get();
        outputs.set(new ArrayList<ZorkaSubmitter<SymbolicRecord>>());

        boolean stopped = false;
        for (ZorkaSubmitter<SymbolicRecord> output : old) {
            if (output instanceof ZorkaService) {
                ((ZorkaService)output).shutdown();
                stopped = true;
            }
        }

        // wait for the threads of the stopped outputs to end; outputs without threads need no wait
        if (stopped) {
            ZorkaUtil.sleep(100);
        }
    }




}
