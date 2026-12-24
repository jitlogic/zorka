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

import javax.xml.namespace.QName;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The processors of {@code CXF_SOAP_SERVICE} and {@code CXF_REST_SERVICE}: each begins a trace only for its own kind of
 * message and drops the rest, the minimum trace time reaches {@code Tracer.traceBegin} in nanoseconds, although
 * {@code soap.trace.time} and {@code rest.trace.time} are milliseconds, and the WSDL operation is found under its
 * {@code javax} and {@code jakarta} message key.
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

    private static Map<String, Object> restMessage() {
        Map<String, Object> msg = new HashMap<String, Object>();
        msg.put("org.apache.cxf.request.method", "GET");
        msg.put("Content-Type", "application/json");
        msg.put("Accept", "text/xml");
        return msg;
    }

    private static SpyProcessor soapBegin(Tracer tracer, boolean trace) {
        return CxfModule.svcBegin(tracer, "SOAP", trace, 250, null);
    }

    private static SpyProcessor restBegin(Tracer tracer, boolean trace) {
        return CxfModule.svcBegin(tracer, "REST", trace, 40, null);
    }

    @Test
    public void soapTraceStartsWithSoapTraceTimeInNanoseconds() {
        Map<String, Object> rec = record(new SoapMessage());
        assertSame(rec, soapBegin(tracer, true).process(rec));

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
        Map<String, Object> rec = record(restMessage());
        assertSame(rec, restBegin(tracer, true).process(rec));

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
        restBegin(tracer, true).process(rec);
        assertEquals("MSG_IN", rec.get("CONTENT_IN"));
        assertEquals("MSG_OUT", rec.get("CONTENT_OUT"));
    }

    @Test
    public void kindIsSoapBeforeRestAndNullForOtherMessages() {
        assertEquals("SOAP", CxfModule.kind(new SoapMessage()));
        SoapMessage overHttp = new SoapMessage();
        overHttp.put("org.apache.cxf.request.method", "POST");
        assertEquals("SOAP", CxfModule.kind(overHttp));
        assertEquals("REST", CxfModule.kind(restMessage()));
        assertNull(CxfModule.kind(new HashMap<String, Object>()));
    }

    @Test
    public void soapMessageBeginsExactlyOneSpanAcrossBothProbes() {
        Map<String, Object> rec = record(new SoapMessage());

        assertNull(restBegin(tracer, true).process(rec));
        assertSame(rec, soapBegin(tracer, true).process(rec));

        assertEquals(1, begins.size());
        assertEquals(250_000_000L, begins.get(0)[1]);
    }

    @Test
    public void restMessageBeginsExactlyOneSpanAcrossBothProbes() {
        Map<String, Object> rec = record(restMessage());

        assertNull(soapBegin(tracer, true).process(rec));
        assertSame(rec, restBegin(tracer, true).process(rec));

        assertEquals(1, begins.size());
        assertEquals(40_000_000L, begins.get(0)[1]);
    }

    @Test
    public void otherMessagesBeginNoSpanInEitherProbe() {
        Map<String, Object> rec = record(new HashMap<String, Object>());

        assertNull(soapBegin(tracer, true).process(rec));
        assertNull(restBegin(tracer, true).process(rec));

        assertTrue(begins.isEmpty());
        assertEquals(1, rec.size());
    }

    @Test
    public void withoutTracingTheMessageIsClassifiedButNoTraceBegins() {
        Map<String, Object> rec = record(new SoapMessage());
        assertSame(rec, soapBegin(tracer, false).process(rec));

        assertTrue(begins.isEmpty());
        assertTrue(attrs.isEmpty());
        assertEquals("SOAP", rec.get(CxfModule.KIND));
    }

    @Test
    public void nonMapMessageIsDroppedByBothProbes() {
        Map<String, Object> rec = record("not a message");
        assertNull(soapBegin(tracer, true).process(rec));
        assertNull(restBegin(tracer, true).process(rec));
        assertTrue(begins.isEmpty());
        assertEquals(1, rec.size());
    }

    /** A Dyn that answers {@code getExchange} and {@code getInMessage} as a CXF message does. */
    private Dyn dynWithInMessage(Map<String, Object> in) {
        final Object exchange = new Object();
        return (Dyn) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Dyn.class},
            (proxy, method, args) -> {
                if (!"call".equals(method.getName())) {
                    return null;
                }
                return "getExchange".equals(args[1]) ? exchange : args[0] == exchange ? in : null;
            });
    }

    private Map<String, Object> submitWithOperation(String key) {
        Map<String, Object> in = new HashMap<String, Object>();
        in.put(key, new QName("urn:x", "sayHello"));
        Map<String, Object> rec = record(new SoapMessage());
        CxfModule.svcSubmit(tracer, dynWithInMessage(in), true).process(rec);
        return rec;
    }

    @Test
    public void javaxOperationKeyGivesTheOperationAsMethod() {
        Map<String, Object> rec = submitWithOperation("javax.xml.ws.wsdl.operation");

        assertEquals("sayHello", rec.get("RPC_METHOD"));
        assertEquals("sayHello", attrs.get("rpc.method"));
    }

    @Test
    public void jakartaOperationKeyGivesTheOperationAsMethod() {
        Map<String, Object> rec = submitWithOperation("jakarta.xml.ws.wsdl.operation");

        assertEquals("sayHello", rec.get("RPC_METHOD"));
        assertEquals("sayHello", attrs.get("rpc.method"));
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
