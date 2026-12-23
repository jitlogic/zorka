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
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.TreeMap;

/**
 * Adds custom attribute to current frame of collected call trace. Current method must be
 * instrumented to trace in order for this processor to take any effect.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class TraceAttrProcessor implements SpyProcessor {

    public final static int FIELD_GETTING_PROCESSOR = 1;

    public final static int STRING_FORMAT_PROCESSOR = 2;

    /**
     * Logger
     */
    private Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * Tracer object
     */
    private Tracer tracer;


    /**
     * Symbol Registry.
     */
    private SymbolRegistry symbolRegistry;

    private int type;

    /**
     * Trace ID (if any).
     */
    private int traceId;

    /** Map attr id -> record field name (field getting processor) or {@link RecordTemplate} */
    private Map<Integer,Object> attrs = new TreeMap<Integer, Object>();

    /** The keys and values of {@link #attrs} in its order, so that a call walks no tree. */
    private final int[] attrIds;
    private final Object[] attrSources;


    /**
     * @param symbolRegistry agent's symbol registry
     * @param tracer         tracer object
     * @param type           processor type (field getting or string formatting)
     * @param attrs          map: name - value/src
     * @param traceName      if processor works not on current record but on given trace
     */
    public TraceAttrProcessor(SymbolRegistry symbolRegistry, Tracer tracer, int type,
                              String traceName, Map<String,String> attrs) {
        this.tracer = tracer;
        this.symbolRegistry = symbolRegistry;
        this.type = type;

        for (Map.Entry<String,String> e : attrs.entrySet()) {
            this.attrs.put(symbolRegistry.symbolId(e.getKey()),
                type == FIELD_GETTING_PROCESSOR ? e.getValue() : RecordTemplate.of(e.getValue()));
        }

        this.attrIds = new int[this.attrs.size()];
        this.attrSources = new Object[this.attrs.size()];
        int i = 0;
        for (Map.Entry<Integer,Object> e : this.attrs.entrySet()) {
            attrIds[i] = e.getKey();
            attrSources[i++] = e.getValue();
        }

        this.traceId = traceName == null ? 0 : symbolRegistry.symbolId(traceName);
    }


    @Override
    public Map<String, Object> process(Map<String, Object> record) {

        TraceHandler handler = null; // the calling thread's, read at the first value

        for (int i = 0; i < attrIds.length; i++) {
            Object val = type == FIELD_GETTING_PROCESSOR ? record.get(attrSources[i])
                : ((RecordTemplate) attrSources[i]).render(record);
            if (val != null) {
                if (handler == null) {
                    handler = tracer.getHandler();
                }
                if (log.isDebugEnabled()) {
                    String frame = ""; // the streaming tracer keeps no record of the current frame
                    if (handler instanceof LTraceHandler) {
                        TraceRecord top = ((LTraceHandler) handler).realTop();
                        frame = " (classId= " + top.getClassId() + " methodId=" + top.getMethodId()
                            + " signatureId=" + top.getSignatureId() + ")";
                    }
                    log.debug("Value: '" + ZorkaUtil.castString(val) + "' stored as trace attribute "
                        + symbolRegistry.symbolName(attrIds[i]) + frame);
                }
                handler.newAttr(traceId, attrIds[i], val);
            } else {
                if (log.isDebugEnabled()) {
                    log.debug("Null value received. ");
                }
            }
        }

        return record;
    }

}
