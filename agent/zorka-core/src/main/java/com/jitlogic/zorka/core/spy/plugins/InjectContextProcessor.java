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
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;

/**
 * Makes the context of an outbound call and writes it into a carrier, without overwriting a trace context the
 * carrier already has (its ids become a link of the current Span instead) or any header it already holds. A carrier that cannot be read or written
 * is skipped. See {@link com.jitlogic.zorka.api.Tracer#injectContext}.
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

        Object cur = rec.get(DTRACE);
        DTraceContext ds = cur instanceof DTraceContext ? (DTraceContext) cur : null;
        if (ds == null) ds = tracer.getHandler().parentDTraceState();
        if (ds == null) {
            return rec;
        }

        ds = TraceContextHeaders.childContext(ds, 0, spanKind);
        tracer.getHandler().setDTraceState(ds);
        rec.put(DTRACE, ds);

        String kind = SPAN_KINDS.get(spanKind & DFK_MASK);
        if (kind != null) tracerLib.newAttr("span.kind", kind);

        Object carrier = carrierField != null ? rec.get(carrierField) : null;
        if (carrier != null && access != null) {
            inject(carrier, ds);
        }

        return rec;
    }

    private void inject(final Object carrier, DTraceContext ds) {
        try {
            String existing = TraceContextHeaders.existingLink(access, carrier);
            if (existing == TraceContextHeaders.NO_CONTEXT) {
                Map<String, Object> headers = new LinkedHashMap<String, Object>();
                TraceContextHeaders.format(ds, headers);
                for (Map.Entry<String, Object> e : headers.entrySet()) {
                    // never replace a header the application set (x-b3-sampled, tracestate, baggage, ...)
                    if (e.getValue() != null && access.get(carrier, e.getKey()) == null) {
                        access.set(carrier, e.getKey(), e.getValue().toString());
                    }
                }
            } else if (!existing.isEmpty()) {
                tracerLib.addLink(existing);
            }
        } catch (Throwable e) {
            if (!logged) {
                logged = true;
                log.debug("Trace context not written to " + carrier.getClass().getName() + ": " + e);
            }
        }
    }
}
