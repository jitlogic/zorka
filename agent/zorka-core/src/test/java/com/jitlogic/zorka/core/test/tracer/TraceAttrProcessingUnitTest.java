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
package com.jitlogic.zorka.core.test.tracer;


import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.plugins.SpyFlagsProcessor;
import com.jitlogic.zorka.core.spy.plugins.TraceAttrProcessor;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;

import org.junit.Test;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;



public class TraceAttrProcessingUnitTest extends BytecodeInstrumentationFixture {

    @Test
    public void testTraceUntaggedAttr() {

        new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.FIELD_GETTING_PROCESSOR, null, ZorkaUtil.<String, String>constMap("SQL", "SQL"))
            .process(ZorkaUtil.<String, Object>map("SQL", "select * from table"));

        traceBuilder.check(0, "action", "newAttr", "attrId", symbols.symbolId("SQL"));
        traceBuilder.check(0, "attrVal", "select * from table");
    }


    @Test
    public void testTraceFormattedAttr() {
        new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.STRING_FORMAT_PROCESSOR, null,
            ZorkaUtil.<String, String>constMap("SQL", "${SQL} GO"))
            .process(ZorkaUtil.<String, Object>map("SQL", "select 1"));

        traceBuilder.check(0, "action", "newAttr", "attrId", symbols.symbolId("SQL"));
        traceBuilder.check(0, "attrVal", "select 1 GO");
    }


    @Test
    public void testConstantAndSingleFieldAttrsAreNotCopied() {
        String constant = "kafka", sql = "select 1";

        new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.STRING_FORMAT_PROCESSOR, null,
            ZorkaUtil.<String, String>constMap("messaging.system", constant))
            .process(ZorkaUtil.<String, Object>map());
        new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.STRING_FORMAT_PROCESSOR, null,
            ZorkaUtil.<String, String>constMap("SQL", "${SQL}"))
            .process(ZorkaUtil.<String, Object>map("SQL", sql));

        assertSame(constant, traceBuilder.get(0, "attrVal"));
        assertSame(sql, traceBuilder.get(1, "attrVal"));
    }


    @Test
    public void testMalformedTemplateDoesNotFailTheConstructor() {
        new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.STRING_FORMAT_PROCESSOR, null,
            ZorkaUtil.<String, String>constMap("SQL", "${SQL~}"));
    }


    /** Attribute names a, b, c, registered so that their ids are in the order c, a, b. */
    private TraceAttrProcessor threeAttrs(String traceName) {
        symbols.symbolId("c");
        symbols.symbolId("a");
        symbols.symbolId("b");
        return new TraceAttrProcessor(symbols, tracerObj, TraceAttrProcessor.FIELD_GETTING_PROCESSOR, traceName,
            ZorkaUtil.<String, String>constMap("a", "A", "b", "B", "c", "C"));
    }


    private List<Object> recordedAttrs() {
        List<Object> attrs = new ArrayList<Object>();
        for (Map<Object, Object> m : traceBuilder.getData()) {
            attrs.add(symbols.symbolName((Integer) m.get("attrId")) + "=" + m.get("attrVal"));
        }
        return attrs;
    }


    @Test
    public void testSeveralAttrsAreSetInTheOrderOfTheirIds() {
        Map<String, Object> record = ZorkaUtil.<String, Object>map("A", 1, "B", 2, "C", 3);

        assertSame(record, threeAttrs(null).process(record));

        assertEquals(Arrays.<Object>asList("c=3", "a=1", "b=2"), recordedAttrs());
    }


    @Test
    public void testNullValuesAreSkipped() {
        threeAttrs(null).process(ZorkaUtil.<String, Object>map("B", 2));

        assertEquals(Arrays.<Object>asList("b=2"), recordedAttrs());
    }


    @Test
    public void testNothingIsSetWhenAllValuesAreNull() {
        threeAttrs(null).process(ZorkaUtil.<String, Object>map());

        assertEquals(0, traceBuilder.size());
    }


    @Test
    public void testFailingValueLeavesTheEarlierAttrsInPlace() {
        Map<String, Object> record = new HashMap<String, Object>() {
            @Override
            public Object get(Object key) {
                if ("A".equals(key)) {
                    throw new IllegalStateException("boom");
                }
                return super.get(key);
            }
        };
        record.put("B", 2);
        record.put("C", 3);

        try {
            threeAttrs(null).process(record);
            fail("the exception is not caught by the processor");
        } catch (IllegalStateException e) {
            assertEquals("boom", e.getMessage());
        }

        assertEquals(Arrays.<Object>asList("c=3"), recordedAttrs());
    }


    @Test
    public void testAttrsGoToTheNamedTrace() {
        threeAttrs("HTTP").process(ZorkaUtil.<String, Object>map("A", 1));
        threeAttrs(null).process(ZorkaUtil.<String, Object>map("A", 1));

        assertEquals(symbols.symbolId("HTTP"), (int) traceBuilder.<Integer>get(0, "traceId"));
        assertEquals(0, (int) traceBuilder.<Integer>get(1, "traceId"));
    }


    @Test
    public void testTraceSetErrorFlags() {
        SpyProcessor sp1 = new SpyFlagsProcessor(true), sp2 = new SpyFlagsProcessor(false);

        Map<String,Object> m = sp1.process(ZorkaUtil.<String, Object>map(".STAGES", 0));

        assertEquals(1 << SpyLib.ON_ERROR, m.get(".STAGES"));

        m = sp2.process(m);
        assertEquals(1 << SpyLib.ON_RETURN, m.get(".STAGES"));

    }

}
