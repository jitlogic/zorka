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
package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;

/**
 * Makes the context of an outbound call and writes it into a carrier, without overwriting a trace context the
 * carrier already has (its ids become a link of the current Span instead) or any header it already holds. A context
 * that has no propagation mode (a parent made by a hand-off or an Async Span) gets the one of {@code tracer.propagation},
 * unless it is dropped. A carrier that cannot be read or written is skipped. See {@link com.jitlogic.zorka.api.Tracer#injectContext}.
 */
public class InjectContextProcessor implements SpyProcessor {

    private static final Logger log = LoggerFactory.getLogger(InjectContextProcessor.class);

    private final Tracer tracer;
    private final TracerLib tracerLib;
    private final int spanKind;
    private final String carrierField;
    private final CarrierAccess access;

    /** One debug line per processor instance: a read-only carrier is an expected case. */
    private volatile boolean logged;

    public InjectContextProcessor(Tracer tracer, TracerLib tracerLib, int spanKind, String carrierField,
                                  CarrierAccess access) {
        this.tracer = tracer;
        this.tracerLib = tracerLib;
        this.spanKind = spanKind;
        this.carrierField = carrierField;
        this.access = access;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> rec) {

        TraceHandler handler = tracer.getHandler();
        Object cur = rec.get(DTRACE);
        DTraceContext ds = cur instanceof DTraceContext ? (DTraceContext) cur : null;
        if (ds == null && !hasOwnContext(handler)) ds = handler.parentDTraceState();
        if (ds != null) {
            ds = TraceContextHeaders.childContext(ds, 0, spanKind);
            // a parent made without a propagation mode (resumed hand-off, Async Span): the child gets the configured
            // one, unless the trace is dropped
            int flags = ds.getFlags();
            if ((flags & (DFM_MASK | F_DROP)) == 0) ds.setFlags(flags | tracerLib.propagationMode());
            handler.setDTraceState(ds);
        } else {
            ds = ownContext(handler);
            if (ds == null) {
                return rec;
            }
        }
        rec.put(DTRACE, ds);

        String kind = SPAN_KINDS.get(spanKind & DFK_MASK);
        if (kind != null) tracerLib.newAttrById(tracerLib.spanKindAttr, kind);

        Object carrier = carrierField != null ? rec.get(carrierField) : null;
        if (carrier != null && access != null) {
            inject(carrier, ds);
        }

        return rec;
    }

    /**
     * True when the current Span has a live context already, for example one an Async Span begun inside it named as
     * its parent: that context is kept (existing contexts are never changed), and the headers carry it.
     */
    private static boolean hasOwnContext(TraceHandler handler) {
        DTraceContext own = handler.getDTraceState();
        return own != null && own.getSpanId() != 0;
    }

    /**
     * The context of the calling thread's own Span, when no context above it gives it a parent: the one it has, or a
     * new one. Spans above it that have no context get one first, outermost first, so the Span joins their trace
     * with the nearest of them as parent; a lone Span gets new ids and no parent. The contexts made here get the
     * propagation mode of {@code tracer.propagation}, so that later calls nested in those Spans write headers too; the
     * Span's own context gets it when it has none, and the kind of the call.
     *
     * @return the context, or null when the thread is in no Span (or its Span cannot hold one)
     */
    private DTraceContext ownContext(TraceHandler handler) {
        if (!handler.isInAnyTrace()) {
            return null;
        }
        DTraceContext ds = handler.getDTraceState();
        if (ds == null) {
            if (!(handler instanceof LTraceHandler)) {
                return null; // the tracer keeps no contexts
            }
            ds = madeSpanContexts((LTraceHandler) handler);
        } else if (!TraceContextHeaders.hasTraceId(ds)) {
            return null; // a dropped context
        }
        int flags = ds.getFlags();
        if ((flags & DFM_MASK) == 0) flags |= tracerLib.propagationMode();
        if ((flags & DFK_MASK) == 0) flags |= spanKind;
        ds.setFlags(flags);
        return ds;
    }

    /**
     * {@link LTraceHandler#currentSpanContext()}, giving the contexts it makes for Spans that had none the propagation
     * mode of {@code tracer.propagation}. Contexts the Spans already had are left as they are.
     */
    private DTraceContext madeSpanContexts(LTraceHandler handler) {
        List<TraceMarker> contextless = new ArrayList<TraceMarker>(2);
        for (TraceRecord tr = handler.realTop(); tr != null; tr = tr.getParent()) {
            TraceMarker tm = tr.getMarker();
            if (tr.hasFlag(TraceRecord.TRACE_BEGIN) && tm != null && tm.getDstate() == null) contextless.add(tm);
        }
        DTraceContext ds = handler.currentSpanContext();
        for (TraceMarker tm : contextless) {
            DTraceContext made = tm.getDstate();
            // a context made below a dropped one is dropped too: it gets no mode, so it writes no headers
            if (made != null && TraceContextHeaders.hasTraceId(made) && (made.getFlags() & (DFM_MASK | F_DROP)) == 0) {
                made.setFlags(made.getFlags() | tracerLib.propagationMode());
            }
        }
        return ds;
    }

    private void inject(final Object carrier, DTraceContext ds) {
        try {
            String existing = TraceContextHeaders.inject(access, carrier, h -> TraceContextHeaders.format(ds, h));
            if (existing != null) {
                tracerLib.addLink(existing);
            }
        } catch (Throwable e) {
            if (!logged) {
                logged = true;
                log.debug("Trace context not written to " + carrier.getClass().getName() + ": " + ThrowableUtil.text(e));
            }
        }
    }
}
