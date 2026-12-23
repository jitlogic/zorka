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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;

import java.util.Map;

/**
 * Marks beginning of a trace.
 *
 * @author rafal.lewczuk
 */
public class TraceBeginProcessor implements SpyProcessor {


    /**
     * Tracer object.
     */
    private Tracer tracer;


    /**
     * Trace name symbol ID.
     */
    private RecordTemplate traceName;

    private SymbolRegistry symbolRegistry;

    /** Id of the Trace Type when its name is fixed, 0 when it is a template filled from each record (or null). */
    private final int traceNameId;

    /**
     * Minimum trace execution time.
     */
    private long minimumTraceTime;


    /**
     * Flags set in trace marker.
     */
    private int flags;

    private int componentAttr;

    private int threadIdAttr;

    private int threadNameAttr;

    /**
     * Creates new trace begin marking processsor.
     *
     * @param tracer           tracer object
     * @param traceName        trace name (or format string)
     * @param minimumTraceTime minimum trace execution time
     */
    public TraceBeginProcessor(Tracer tracer, String traceName, long minimumTraceTime, int flags, SymbolRegistry symbolRegistry) {
        this.tracer = tracer;
        this.traceName = RecordTemplate.of(traceName);
        this.symbolRegistry = symbolRegistry;
        this.traceNameId = traceName != null && !traceName.contains("${") ? symbolRegistry.symbolId(traceName) : 0;
        this.minimumTraceTime = minimumTraceTime;
        this.flags = flags;
        this.componentAttr = symbolRegistry.symbolId("component");
        this.threadIdAttr = symbolRegistry.symbolId("thread.id");
        this.threadNameAttr = symbolRegistry.symbolId("thread.name");
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        TraceHandler traceHandler = tracer.getHandler();
        String traceType = traceName.render(record);
        int traceTypeId = traceNameId != 0 ? traceNameId : symbolRegistry.symbolId(traceType);
        traceHandler.traceBegin(traceTypeId, System.currentTimeMillis(), flags);
        traceHandler.newAttr(-1, componentAttr, traceType);

        Thread t = Thread.currentThread();
        traceHandler.newAttr(-1, threadIdAttr, ""+t.getId());

        if (0 != (flags & TraceMarker.THREAD_NAME_ATTR)) {
            traceHandler.newAttr(-1, threadNameAttr, t.getName());
        }

        if (minimumTraceTime >= 0) {
            traceHandler.setMinimumTraceTime(minimumTraceTime);
        }

        return record;
    }
}
