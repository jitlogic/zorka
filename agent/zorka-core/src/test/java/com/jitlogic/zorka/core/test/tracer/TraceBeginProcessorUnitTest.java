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
import com.jitlogic.zorka.core.spy.plugins.TraceBeginProcessor;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;

import org.junit.Test;
import static org.junit.Assert.*;


public class TraceBeginProcessorUnitTest extends BytecodeInstrumentationFixture {

    private TraceBeginProcessor processor(String traceName) {
        return new TraceBeginProcessor(tracerObj, traceName, -1, 0, symbols);
    }

    @Test
    public void testFormattedTraceName() {
        processor("${METHOD} ${PATH:/}").process(ZorkaUtil.<String, Object>map("METHOD", "GET"));

        traceBuilder.check(0, "action", "traceBegin", "traceId", symbols.symbolId("GET /"));
        traceBuilder.check(1, "action", "newAttr", "attrId", symbols.symbolId("component"));
        traceBuilder.check(1, "attrVal", "GET /");
    }

    @Test
    public void testConstantAndSingleFieldNamesAreNotCopied() {
        String constant = "HTTP", name = "GET /x";

        processor(constant).process(ZorkaUtil.<String, Object>map());
        processor("${NAME}").process(ZorkaUtil.<String, Object>map("NAME", name));

        // traceBegin, component, thread.id of each
        assertSame(constant, traceBuilder.get(1, "attrVal"));
        assertSame(name, traceBuilder.get(4, "attrVal"));
    }

    @Test
    public void testMalformedTemplateDoesNotFailTheConstructor() {
        processor("${NAME~}");
    }
}
