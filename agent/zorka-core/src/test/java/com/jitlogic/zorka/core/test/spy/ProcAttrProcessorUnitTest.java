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
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.plugins.ProcAttrProcessor;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.management.openmbean.CompositeData;
import javax.management.openmbean.CompositeDataSupport;
import javax.management.openmbean.CompositeType;
import javax.management.openmbean.OpenType;
import javax.management.openmbean.SimpleType;
import javax.management.openmbean.TabularData;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ProcAttrProcessorUnitTest extends ZorkaFixture {

    @Test
    public void nullValueOfUnprintableRecordGivesOneWarning() {
        // the tracer library is not used when there is nothing to process
        ProcAttrProcessor processor = new ProcAttrProcessor(null, TracerLib.PA_WARN_ON_NULL, "x.", "MISSING");
        Map<String, Object> record = ZorkaUtil.map("E0", new GlueFixtures.Hostile());

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        try {
            assertSame(record, processor.process(record));

            int warnings = 0;
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.WARN
                        && ProcAttrProcessor.class.getSimpleName().equals(m.getTag())) {
                    warnings++;
                }
            }
            assertEquals(1, warnings);
        } finally {
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }


    /** As {@link ObjectInspector#get} does: what a path below a table does not find is not there. */
    @Test
    public void columnMissingBelowATableIsNoValue() throws Exception {
        CompositeData row = new CompositeDataSupport(new CompositeType("t", "t", new String[]{"a"},
                new String[]{"a"}, new OpenType<?>[]{SimpleType.STRING}), new String[]{"a"}, new Object[]{"v"});
        // answers every get with the row
        TabularData table = (TabularData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{TabularData.class}, (proxy, method, args) -> row);
        Map<String, Object> record = ZorkaUtil.map("L", table);

        assertSame(record, new ProcAttrProcessor(null, 0, "x.", "L", "k", "nosuch").process(record));
    }


    /** Runs {@code tracer.procAttr(flags, prefix, "L")} on the value inside a traced frame and returns the frame. */
    private TraceRecord procAttr(int flags, String prefix, Object value) {
        LTraceHandler handler = ((LTracer) agentInstance.getTracer()).getLtHandler();
        handler.traceEnter(1, 10L);
        Map<String, Object> record = ZorkaUtil.map("L", value);

        SpyProcessor processor = tracer.procAttr(flags, prefix, "L");
        assertTrue(processor.process(record) == record);

        return handler.realTop();
    }

    @Test
    public void unprintableListValueIsStoredAsErrorText() {
        TraceRecord tr = procAttr(TracerLib.PA_LIST_OF_ANY | TracerLib.PA_TO_STRING, "x",
                Arrays.asList("a", new GlueFixtures.Hostile(), "b", null));

        assertEquals("a", tr.getAttr(sid("x.0")));
        assertEquals("<ERR: hostile>", tr.getAttr(sid("x.1")));
        assertEquals("b", tr.getAttr(sid("x.2")));
        assertEquals("null", tr.getAttr(sid("x.3")));
    }

    @Test
    public void valueWithNullTextIsStoredAsNull() {
        Object nameless = new Object() {
            @Override
            public String toString() {
                return null;
            }
        };

        TraceRecord tr = procAttr(TracerLib.PA_LIST_OF_ANY | TracerLib.PA_TO_STRING, "x",
                Arrays.asList(nameless));

        assertEquals("null", tr.getAttr(sid("x.0")));
    }

    @Test
    public void unprintableMapValueDoesNotStopTheFollowingEntries() {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("a", new GlueFixtures.Hostile());
        map.put("b", "c");

        TraceRecord tr = procAttr(TracerLib.PA_MAP_OF_ANY | TracerLib.PA_TO_STRING, "x.", map);

        assertEquals("<ERR: hostile>", tr.getAttr(sid("x.a")));
        assertEquals("c", tr.getAttr(sid("x.b")));
    }

    @Test
    public void withoutToStringTheValueItselfIsStored() {
        Object hostile = new GlueFixtures.Hostile();

        TraceRecord tr = procAttr(TracerLib.PA_LIST_OF_ANY, "x", Arrays.asList(hostile));

        assertTrue(tr.getAttr(sid("x.0")) == hostile);
    }
}
