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

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.ZicoOutput;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceGroupRules;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;

/** A record that the trace output queue rejects is counted as dropped, not submitted, and logged at most once a minute. */
public class TraceQueueDropUnitTest extends ZorkaFixture {

    private static final int MS = 1000000;

    private final SymbolRegistry symbols = new SymbolRegistry();
    private final int t1 = symbols.symbolId("TRACE1");
    private final int mi = symbols.methodId(new SymbolicMethod(
            symbols.symbolId("some.Class"), symbols.symbolId("someMethod"), symbols.symbolId("()V")));

    @Before
    public void resetWarning() {
        TraceGroupRules.resetQueueFullWarning();
        tracer.setTracerMinTraceTime(50);
    }

    /** An output that was never started: takes {@code qlen} records, then rejects. */
    private static ZorkaAsyncThread<SymbolicRecord> unstartedOutput(int qlen) {
        return new ZorkaAsyncThread<SymbolicRecord>("TEST-OUTPUT", qlen, 1) {
            @Override
            protected void process(List<SymbolicRecord> obj) {
            }
        };
    }

    private void oneTrace(LTraceHandler h, long start) {
        h.traceEnter(mi, start);
        h.traceBegin(t1, start, TraceMarker.DROP_INTERIM);
        h.traceReturn(start + 100 * MS);
    }

    @Test
    public void testFullQueueCountsDropAndWarns() {
        LTraceHandler h = new LTraceHandler(unstartedOutput(1), symbols, null);
        long submitted = AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED);
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED);

        try (MetricLogCapture log = new MetricLogCapture()) {
            oneTrace(h, 100 * MS);
            assertEquals("accepted: submitted only", submitted + 1, AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED));
            assertEquals(dropped, AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED));
            assertEquals(0, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());

            oneTrace(h, 300 * MS);
            assertEquals("rejected: not submitted", submitted + 1, AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED));
            assertEquals("rejected: dropped", dropped + 1, AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());
        }
    }

    @Test
    public void testFullHttpOutputCountsDropAndWarns() {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.qlen", "1");
        HttpHandler unused = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                return null; // never called: the output is not started
            }
        };
        LTraceHandler h = new LTraceHandler(
                new LTraceOutput(new ZorkaConfig(new Properties()), conf, symbols, new HttpTraceTransport(unused)),
                symbols, null);
        long submitted = AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED);
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED);

        try (MetricLogCapture log = new MetricLogCapture()) {
            oneTrace(h, 100 * MS);
            oneTrace(h, 300 * MS);
            oneTrace(h, 500 * MS);
            assertEquals("one accepted", submitted + 1, AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED));
            assertEquals("two refused", dropped + 2, AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED));
            assertEquals("one warning line", 1, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());
        }
    }

    @Test
    public void testManyDropsLogOneLine() {
        LTraceHandler h = new LTraceHandler(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return false;
            }
        }, symbols, null);
        long submitted = AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED);
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED);

        try (MetricLogCapture log = new MetricLogCapture()) {
            for (int i = 0; i < 1000; i++) {
                oneTrace(h, (100 + 200L * i) * MS);
            }
            assertEquals(dropped + 1000, AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED));
            assertEquals(submitted, AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "tracer.net.http.qlen").size());
        }
    }

    /** One trace of the tracer, refused by its output; returns the warnings about it. */
    private List<String> warningsOfRefusedTrace(LTracer ltracer) {
        ltracer.addOutput(record -> false);
        try (MetricLogCapture log = new MetricLogCapture()) {
            oneTrace(ltracer.getLtHandler(), 100 * MS);
            return log.lines(ZorkaLogLevel.WARN, "Trace output queue full");
        }
    }

    private static String warning(String http, String zabbix) {
        return "WARN Trace output queue full: 1 trace record(s) dropped since last warning; raise " + http
                + " (default " + ZicoOutput.DEFAULT_QLEN + "; " + zabbix + " for the Zabbix trace output)";
    }

    @Test
    public void testWarningShowsTheAgentKeysWithoutNames() {
        assertEquals(Collections.singletonList(warning("tracer.net.http.qlen", "tracer.net.qlen")),
                warningsOfRefusedTrace(new LTracer(null, symbols, null)));
    }

    @Test
    public void testWarningShowsTheNamesOfTheAgentsConfiguration() {
        Properties props = new Properties();
        props.setProperty("tracer.tuner", "no");
        AgentConfig named = new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> "my." + key);
        try {
            LTracer ltracer = (LTracer) new AgentInstance(named, new TestSpyRetransformer()).getTracer();

            assertEquals(Collections.singletonList(warning("my.tracer.net.http.qlen", "my.tracer.net.qlen")),
                    warningsOfRefusedTrace(ltracer));
        } finally {
            MainSubmitter.setTracer(agentInstance.getTracer()); // getTracer() installed its own
        }
    }

    @Test
    public void testWarningShowsTheNamesGivenToTheTracer() {
        LTracer ltracer = new LTracer(null, symbols, null);
        ltracer.setQueueNames("<http>", "<zabbix>");

        assertEquals(Collections.singletonList(warning("<http>", "<zabbix>")), warningsOfRefusedTrace(ltracer));
    }
}
