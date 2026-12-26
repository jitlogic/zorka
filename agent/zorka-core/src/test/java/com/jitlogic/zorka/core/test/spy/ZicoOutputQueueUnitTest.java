package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The trace output names the queue setting that takes effect ({@code tracer.net.http.qlen}) and its value in the log. */
public class ZicoOutputQueueUnitTest {

    private final SymbolRegistry reg = new SymbolRegistry();

    private LTraceOutput unstartedOutput(Map<String, String> conf) {
        HttpHandler ok = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                return null; // never called: the output is not started
            }
        };
        return new LTraceOutput(new ZorkaConfig(new Properties()), conf, reg, new HttpTraceTransport(ok));
    }

    private SymbolicRecord ltrace() {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(reg.symbolId("com.example.Foo"));
        tr.setMethodId(reg.symbolId("bar"));
        tr.setSignatureId(reg.symbolId("()V"));
        tr.setMarker(new TraceMarker(tr, reg.symbolId("trace"), 1L));
        return tr;
    }

    private int accepted(LTraceOutput out, int max) {
        int n = 0;
        while (n < max && out.submit(ltrace())) {
            n++;
        }
        return n;
    }

    @Test
    public void testConfiguredLengthIsLoggedAndApplied() {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "256");
        try (MetricLogCapture log = new MetricLogCapture()) {
            LTraceOutput out = unstartedOutput(conf);
            List<String> info = log.lines(ZorkaLogLevel.INFO, "tracer.net.http.qlen");
            assertEquals(1, info.size());
            assertTrue(info.get(0), info.get(0).contains("256"));
            assertEquals(0, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());
            assertEquals(256, accepted(out, 5000));
        }
    }

    @Test
    public void testDefaultLengthIsLogged() {
        try (MetricLogCapture log = new MetricLogCapture()) {
            LTraceOutput out = unstartedOutput(new HashMap<String, String>());
            List<String> info = log.lines(ZorkaLogLevel.INFO, "tracer.net.http.qlen");
            assertEquals(1, info.size());
            assertTrue(info.get(0), info.get(0).contains("4096"));
            assertEquals(0, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());
            assertEquals(4096, accepted(out, 5000));
        }
    }

    @Test
    public void testInvalidLengthWarnsAndUsesDefault() {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "abc");
        try (MetricLogCapture log = new MetricLogCapture()) {
            LTraceOutput out = unstartedOutput(conf);
            List<String> warn = log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen");
            assertEquals(1, warn.size());
            assertTrue(warn.get(0), warn.get(0).contains("abc"));
            assertEquals(4096, accepted(out, 5000));
        }
    }
}
