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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The processors of {@code CXF_SERVICE}: the minimum trace time reaches {@code Tracer.traceBegin} in nanoseconds,
 * although {@code soap.trace.time} and {@code rest.trace.time} are milliseconds.
 */
public class CxfModuleUnitTest {

    private final List<Object[]> begins = new ArrayList<Object[]>();
    private final Map<String, Object> attrs = new HashMap<String, Object>();

    private final Tracer tracer = (Tracer) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{Tracer.class}, (proxy, method, args) -> {
            if ("traceBegin".equals(method.getName())) {
                begins.add(new Object[]{args[0], args[1]});
                return null;
            }
            if ("newAttr".equals(method.getName())) {
                attrs.put((String) args[0], args[1]);
                return null;
            }
            throw new UnsupportedOperationException(method.getName());
        });

    private Map<String, Object> record(Object msg) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);
        return rec;
    }

    @Test
    public void soapTraceStartsWithSoapTraceTimeInNanoseconds() {
        Map<String, Object> rec = record(new SoapMessage());
        assertSame(rec, CxfModule.svcBegin(tracer, true, 250, 40).process(rec));

        assertEquals(1, begins.size());
        assertEquals("http", begins.get(0)[0]);
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("SOAP", rec.get(CxfModule.KIND));
        assertEquals(250_000_000L, begins.get(0)[1]);
        assertEquals("XML_IN", rec.get("CONTENT_IN"));
        assertEquals("XML_OUT", rec.get("CONTENT_OUT"));
    }

    @Test
    public void restTraceStartsWithRestTraceTimeInNanoseconds() {
        Map<String, Object> msg = new HashMap<String, Object>();
        msg.put("org.apache.cxf.request.method", "GET");
        msg.put("Content-Type", "application/json");
        msg.put("Accept", "text/xml");
        Map<String, Object> rec = record(msg);
        CxfModule.svcBegin(tracer, true, 250, 40).process(rec);

        assertEquals(1, begins.size());
        assertEquals("http", begins.get(0)[0]);
        assertEquals("REST", rec.get(CxfModule.KIND));
        assertEquals(40_000_000L, begins.get(0)[1]);
        assertEquals("JSON_IN", rec.get("CONTENT_IN"));
        assertEquals("XML_OUT", rec.get("CONTENT_OUT"));
    }

    @Test
    public void otherContentTypesAreMsg() {
        Map<String, Object> msg = new HashMap<String, Object>();
        msg.put("org.apache.cxf.request.method", "POST");
        msg.put("Content-Type", "text/plain");
        Map<String, Object> rec = record(msg);
        CxfModule.svcBegin(tracer, true, 250, 40).process(rec);
        assertEquals("MSG_IN", rec.get("CONTENT_IN"));
        assertEquals("MSG_OUT", rec.get("CONTENT_OUT"));
    }

    @Test
    public void otherMessagesStartNoTrace() {
        Map<String, Object> rec = record(new HashMap<String, Object>());
        CxfModule.svcBegin(tracer, true, 250, 40).process(rec);

        assertTrue(begins.isEmpty());
        assertEquals("MSG_IN", rec.get("CONTENT_IN"));
        assertEquals("MSG_OUT", rec.get("CONTENT_OUT"));
    }

    @Test
    public void withoutTracingTheMessageIsClassifiedButNoTraceBegins() {
        Map<String, Object> rec = record(new SoapMessage());
        CxfModule.svcBegin(tracer, false, 250, 40).process(rec);

        assertTrue(begins.isEmpty());
        assertTrue(attrs.isEmpty());
        assertEquals("SOAP", rec.get(CxfModule.KIND));
    }

    @Test
    public void nonMapMessageIsLeftAlone() {
        Map<String, Object> rec = record("not a message");
        assertSame(rec, CxfModule.svcBegin(tracer, true, 250, 40).process(rec));
        assertTrue(begins.isEmpty());
        assertEquals(1, rec.size());
    }

    @Test
    public void submitWithoutInMessageAttachesNothing() {
        Dyn noExchange = (Dyn) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Dyn.class},
            (proxy, method, args) -> null);
        Map<String, Object> rec = record(new SoapMessage());
        SpyProcessor submit = CxfModule.svcSubmit(tracer, noExchange, true);
        assertSame(rec, submit.process(rec));
        assertTrue(attrs.isEmpty());
        assertEquals(1, rec.size());
    }
}
