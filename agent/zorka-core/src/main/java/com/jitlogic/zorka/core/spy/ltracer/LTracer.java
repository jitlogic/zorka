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


    /** Creates a tracer with the default Async Span bounds. */
    public LTracer(ZtxMatcherSet matcherSet, SymbolRegistry symbolRegistry, TracerTuner tuner) {
        this(matcherSet, symbolRegistry, tuner, new AsyncTable(AgentConfigProps.TRACER_ASYNC_MAX_DEFV,
                AgentConfigProps.TRACER_ASYNC_TIMEOUT_DEFV * 1000000L, System::nanoTime));
    }


    public LTracer(ZtxMatcherSet matcherSet, SymbolRegistry symbolRegistry, TracerTuner tuner, AsyncTable asyncTable) {
        super(matcherSet, symbolRegistry, tuner);
        this.asyncTable = asyncTable;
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


    /**
     * Begins an Async Span keyed by an object, as a child of the innermost Span of the calling thread (or as a
     * Root Span when there is none). Does nothing for a null key or when the key already has an open Async Span.
     *
     * @param traceType Trace Type of the Span
     * @param key       key object (compared by identity, held weakly)
     * @param mid       method id shown as the method of the Span
     */
    public void asyncBegin(String traceType, Object key, int mid) {
        AsyncTable table = asyncTable;
        if (key == null || !asyncEnabled || table.get(key) != null) {
            return;
        }

        LTraceHandler handler = getLtHandler();
        DTraceContext parent = handler.currentSpanContext();
        boolean root = parent == null || parent.getSpanId() == 0;
        TraceGroup group = root ? new TraceGroup() : handler.currentGroup();

        TraceMarker marker = new TraceMarker(symbolRegistry.symbolId(traceType), System.currentTimeMillis());
        marker.setMinimumTime(TraceMarker.getMinTraceTime());
        marker.setDstate(LTraceHandler.spanContext(parent));
        marker.setGroup(group, root);

        TraceRecord record = new TraceRecord();
        record.setMid(mid);
        record.setTstart(table.now());
        record.setCalls(1);
        record.markFlag(TraceRecord.TRACE_BEGIN);
        record.setMarker(marker);
        record.setAttr(symbolRegistry.symbolId("component"), TraceHandler.truncAttr(traceType));

        if (table.putIfAbsent(key, new AsyncSpan(record, group, root)) == AsyncTable.Put.ADDED) {
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_BEGUN);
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


    /**
     * Ends the key's Async Span on the calling thread and emits it by the rules of its trace group.
     *
     * @param error null or {@code Boolean.FALSE}: no error; a Throwable: error and recorded exception; other: error
     */
    public void asyncEnd(Object key, Object error) {
        AsyncTable table = asyncTable;
        if (key == null || !asyncEnabled || !(table.get(key) instanceof AsyncSpan)) {
            return;
        }
        AsyncTable.Entry e = table.remove(key);
        if (!(e instanceof AsyncSpan)) {
            return;
        }
        AsyncSpan span = (AsyncSpan) e;
        AgentDiagnostics.inc(AgentDiagnostics.ASYNC_ENDED);

        TraceRecord record = span.finish(table.now(), error, symbolRegistry);
        TraceMarker marker = record.getMarker();
        boolean ownSubmit = record.getDuration() >= marker.getMinimumTime() || marker.hasFlag(TraceMarker.SUBMIT_TRACE);

        if (span.isOwner()) {
            TraceGroupRules.ownerEnded(this, symbolRegistry, record, ownSubmit);
        } else {
            TraceGroupRules.memberEnded(this, record, span.getGroup(), ownSubmit);
        }
    }


    /**
     * Binds the key to the context of the calling thread's current Span (a hand-off). Does nothing for a null key,
     * without a current Span, or with a dropped context. A key that holds an Async Span keeps it; one that holds an
     * earlier hand-off is rebound to the newer context.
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
        switch (table.putIfAbsent(key, entry)) {
            case ADDED:
                AgentDiagnostics.inc(AgentDiagnostics.HAND_OFFS);
                break;
            case EXISTS:
                AsyncTable.Entry old = table.get(key);
                if (old instanceof HandOff && table.replace(key, old, entry)) {
                    AgentDiagnostics.inc(AgentDiagnostics.HAND_OFFS);
                }
                break;
            default: // OVERFLOW: counted by the table
                break;
        }
    }


    /**
     * At entry of the receiving method: begins a child Span of the key's hand-off (or Async Span) on the current
     * frame; it ends when the method returns. Does nothing for a null key or when the thread is already in a trace.
     *
     * @param traceType Trace Type of the child Span
     */
    public void resume(Object key, String traceType) {
        if (key == null || !asyncEnabled) {
            return;
        }
        LTraceHandler handler = getLtHandler();
        if (handler.realTop().inTrace()) {
            return; // the work is in a Call Tree already
        }

        DTraceContext parent;
        TraceGroup group;
        AsyncTable.Entry e = asyncTable.get(key);
        if (e instanceof AsyncSpan) {
            parent = ((AsyncSpan) e).getContext();
            group = ((AsyncSpan) e).getGroup();
        } else if (e instanceof HandOff) {
            parent = ((HandOff) e).getContext();
            group = ((HandOff) e).getGroup();
        } else {
            AgentDiagnostics.inc(AgentDiagnostics.RESUME_MISSES);
            return;
        }

        handler.resumeSpan(symbolRegistry.symbolId(traceType), LTraceHandler.spanContext(parent), group);
        handler.newAttr(-1, symbolRegistry.symbolId("component"), traceType);
        handler.newAttr(-1, symbolRegistry.symbolId("thread.id"), "" + Thread.currentThread().getId());
        AgentDiagnostics.inc(AgentDiagnostics.RESUMES);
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
        boolean submitted = false;
        for (ZorkaSubmitter<SymbolicRecord> output : outputs.get()) {
            submitted |= output.submit(record);
        }
        return submitted;
    }

    @Override
    public synchronized void shutdown() {
        List<ZorkaSubmitter<SymbolicRecord>> old = outputs.get();
        outputs.set(new ArrayList<ZorkaSubmitter<SymbolicRecord>>());

        for (ZorkaSubmitter<SymbolicRecord> output : old) {
            if (output instanceof ZorkaService) {
                ((ZorkaService)output).shutdown();
            }
        }

        if (old.size() > 0) {
            ZorkaUtil.sleep(100);
        }
    }




}
